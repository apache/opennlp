/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.dl;

import java.io.File;
import java.io.IOException;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.commons.Internal;
import opennlp.tools.tokenize.SubwordPiece;
import opennlp.tools.tokenize.SubwordTokenizer;
import opennlp.tools.tokenize.WordpieceEncoder;
import opennlp.tools.tokenize.WordpieceTokenizer;
import opennlp.tools.util.InvalidFormatException;
import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.Span;
import opennlp.tools.util.StringUtil;
import opennlp.tools.util.normalizer.AlignedText;
import opennlp.tools.util.normalizer.Alignment;
import opennlp.tools.util.normalizer.CharClass;

/**
 * Base class for OpenNLP deep-learning classes using ONNX Runtime.
 */
public abstract class AbstractDL implements AutoCloseable {

  private static final Logger logger = LoggerFactory.getLogger(AbstractDL.class);

  /** How long {@link #close()} waits for running inference before it gives up. */
  private static final long CLOSE_TIMEOUT_SECONDS = 30;

  public static final String INPUT_IDS = "input_ids";
  public static final String ATTENTION_MASK = "attention_mask";
  public static final String TOKEN_TYPE_IDS = "token_type_ids";

  private static final String TOKENIZER_MODEL_KEY = "model";
  private static final String TOKENIZER_TYPE_KEY = "type";
  private static final String TOKENIZER_VOCAB_KEY = "vocab";
  private static final String TOKENIZER_SUBWORD_PREFIX_KEY = "continuing_subword_prefix";
  private static final String TOKENIZER_ADDED_TOKENS_KEY = "added_tokens";
  private static final String TOKENIZER_ID_KEY = "id";
  private static final String TOKENIZER_CONTENT_KEY = "content";
  private static final String TOKENIZER_NORMALIZER_KEY = "normalizer";
  private static final String TOKENIZER_LOWERCASE_KEY = "lowercase";
  /** The only {@code model.type} of a {@code tokenizer.json} the WordPiece encoder can use. */
  private static final String WORDPIECE_MODEL_TYPE = "WordPiece";
  /** The continuing subword prefix the WordPiece encoder assumes. */
  private static final String WORDPIECE_SUBWORD_PREFIX = "##";
  /** The first non-whitespace character of a vocabulary file that is read as JSON. */
  private static final String JSON_OBJECT_START = "{";
  /** The padding token of a BERT vocabulary. */
  private static final String BERT_PAD_TOKEN = "[PAD]";
  /** The padding token of a RoBERTa vocabulary. */
  private static final String ROBERTA_PAD_TOKEN = "<pad>";

  protected final OrtEnvironment env;

  /**
   * The ONNX session. Subclasses must run it through {@link #withSession(SessionCall)}, so that
   * {@link #close()} never frees it during a run.
   */
  protected final OrtSession session;
  protected final SubwordTokenizer tokenizer;
  protected final Map<String, Integer> vocab;

  private final OrtSession.SessionOptions ownedSessionOptions;

  /** Set by the first {@link #close()}, after which new runs are rejected. */
  private final AtomicBoolean closed = new AtomicBoolean();

  /**
   * Whether the session and its options were freed. Only accessed while the write lock of
   * {@link #sessionLock} is held, so a {@link #close()} that could not get the lock leaves it
   * {@code false} and a later call can still free them.
   */
  private boolean released;

  /**
   * Read-locked by every {@link OrtSession#run} call and write-locked by {@link #close()}, so
   * the native session is never freed while a run is still using it.
   */
  private final ReentrantReadWriteLock sessionLock = new ReentrantReadWriteLock();

  /**
   * A unit of work that uses the ONNX session, see {@link #withSession(SessionCall)}.
   *
   * @param <T> The type of the result.
   */
  @FunctionalInterface
  @Internal(since = "3.1.0")
  protected interface SessionCall<T> {

    /**
     * Uses the session.
     *
     * @param session The ONNX session.
     * @return The result.
     * @throws OrtException Thrown if the session fails.
     */
    T call(OrtSession session) throws OrtException;
  }

  /**
   * A half-open range of token indices covered by one chunk.
   *
   * @param start The inclusive index of the first token of the chunk.
   * @param end   The exclusive index after the last token of the chunk.
   */
  @Internal(since = "3.0.0")
  protected record ChunkRange(int start, int end) {
  }

  /**
   * A rejoined chunk paired with its half-open character span in the text it was split from, so a
   * chunk's decoded entities can be located within the region the chunk actually covers.
   *
   * @param text  The chunk text, the chunk's whitespace tokens rejoined with single ASCII spaces.
   * @param start The inclusive character offset of the chunk in the source text.
   * @param end   The exclusive character offset of the chunk in the source text.
   */
  @Internal(since = "3.0.0")
  protected record TextChunk(String text, int start, int end) {
  }

  /**
   * The {@link InferenceOptions} values a component reads during inference, copied once at
   * construction so later changes to the options object do not affect a shared instance.
   *
   * @param includeAttentionMask Whether the {@value AbstractDL#ATTENTION_MASK} input is passed
   *     to the model.
   * @param includeTokenTypeIds Whether the {@value AbstractDL#TOKEN_TYPE_IDS} input is passed
   *     to the model.
   * @param documentSplitSize The maximum number of whitespace tokens per chunk.
   * @param splitOverlapSize The number of whitespace tokens shared by consecutive chunks.
   * @param normalizeWhitespace Whether Unicode whitespace is folded to ASCII spaces.
   * @param normalizeDashes Whether Unicode dashes are folded to the ASCII hyphen.
   */
  @Internal(since = "3.0.0")
  protected record InferenceSettings(boolean includeAttentionMask, boolean includeTokenTypeIds,
                                     int documentSplitSize, int splitOverlapSize,
                                     boolean normalizeWhitespace, boolean normalizeDashes) {

    /**
     * Copies the inference values of {@code options}.
     *
     * @param options The options to copy. Must not be {@code null}.
     * @return The settings.
     * @throws IllegalArgumentException Thrown if {@code options} is {@code null}.
     */
    public static InferenceSettings from(final InferenceOptions options) {
      ParamChecks.requireNonNullArg(options, "options");
      return new InferenceSettings(options.isIncludeAttentionMask(),
          options.isIncludeTokenTypeIds(), options.getDocumentSplitSize(),
          options.getSplitOverlapSize(), options.isNormalizeWhitespace(),
          options.isNormalizeDashes());
    }
  }

  /**
   * Initializes the shared, immutable inference state: the ONNX environment and session,
   * the loaded vocabulary and the configured tokenizer. These fields are {@code final}
   * and assigned exactly once here, so a fully constructed instance is safely published
   * and can be shared across threads.
   *
   * @param model The ONNX model file.
   * @param vocabulary The vocabulary file matching the model.
   * @param sessionOptions The session options (e.g. CUDA execution provider); build with
   *     {@link #sessionOptions(InferenceOptions)} when honoring {@link InferenceOptions}.
   *     This instance owns them: they stay open until {@link #close()} closes the session
   *     and then the options. The caller must not close or reuse them. If construction fails,
   *     the options are closed before the exception is thrown.
   * @param lowerCase {@code true} for uncased models (lower casing and accent stripping
   *     during tokenization), {@code false} for cased models. A {@code tokenizer.json} that
   *     sets {@code normalizer.lowercase} must agree with it.
   *
   * @throws OrtException Thrown if the {@code model} cannot be loaded.
   * @throws UnsatisfiedLinkError Thrown if ONNX Runtime's native library cannot be loaded. If
   *     the classpath bundles no ONNX Runtime native library for the detected operating system
   *     and architecture, the error names them and points to the ONNX Runtime platforms section
   *     of the manual, followed by the loader error, which is also its cause.
   * @throws NoClassDefFoundError Thrown if ONNX Runtime's static initialization failed, in this
   *     or an earlier call, with the same guidance on a platform the classpath does not bundle.
   * @throws IOException Thrown if the {@code model} or {@code vocabulary} cannot be read.
   * @throws InvalidFormatException Thrown if a JSON {@code vocabulary} is malformed, has an
   *     unsupported layout, or sets {@code normalizer.lowercase} to the other value than
   *     {@code lowerCase}.
   * @throws IllegalArgumentException Thrown if {@code model}, {@code vocabulary} or
   *     {@code sessionOptions} is {@code null}, or if the vocabulary lacks the selected
   *     classification, separator or unknown token.
   */
  protected AbstractDL(final File model, final File vocabulary,
                       final OrtSession.SessionOptions sessionOptions, final boolean lowerCase)
      throws IOException, OrtException {
    ParamChecks.requireNonNullArg(sessionOptions, "sessionOptions");
    this.ownedSessionOptions = sessionOptions;
    try {
      ParamChecks.requireNonNullArg(model, "model");
      ParamChecks.requireNonNullArg(vocabulary, "vocabulary");
      this.env = initializeNative(OrtEnvironment::getEnvironment);
      final OrtSession createdSession = env.createSession(model.getPath(), sessionOptions);
      try {
        final Vocabulary loaded = readVocabFile(vocabulary);
        requireLowerCase(vocabulary, loaded, lowerCase);
        this.vocab = Map.copyOf(loaded.ids());
        this.tokenizer = createWordpieceEncoder(vocab, lowerCase);
      } catch (IOException | RuntimeException e) {
        // Vocabulary/tokenizer init failed after the native session was created; close it
        // so a partially constructed instance never leaks the ONNX session.
        try {
          createdSession.close();
        } catch (OrtException suppressed) {
          e.addSuppressed(suppressed);
        }
        throw e;
      }
      this.session = createdSession;
    } catch (IOException | RuntimeException | OrtException e) {
      // This instance is never returned, so close() will not run.
      try {
        ownedSessionOptions.close();
      } catch (RuntimeException suppressed) {
        e.addSuppressed(suppressed);
      }
      throw e;
    }
  }

  /**
   * Directly assigns the shared inference state. This seam exists for unit tests that need to
   * construct a component without loading an ONNX model (e.g. passing a {@code null}
   * {@link OrtSession} to exercise inference-failure handling). The fields remain {@code final}
   * and are assigned exactly once, so safe publication is preserved.
   *
   * @param env The ONNX environment, or {@code null} in tests.
   * @param session The ONNX session, or {@code null} in tests that do not run inference.
   *     No session options are owned.
   * @param vocab The vocabulary used by the tokenizer.
   * @param lowerCase {@code true} for uncased models, {@code false} for cased models.
   */
  protected AbstractDL(final OrtEnvironment env, final OrtSession session,
                       final Map<String, Integer> vocab, final boolean lowerCase) {
    this.env = env;
    this.session = session;
    this.ownedSessionOptions = null;
    this.vocab = vocab;
    this.tokenizer = createWordpieceEncoder(vocab, lowerCase);
  }

  /**
   * Builds ONNX session options from the given {@link InferenceOptions}, enabling the CUDA
   * execution provider on the configured device when GPU inference is requested.
   *
   * @param inferenceOptions The inference options to read the GPU and thread configuration from.
   * @return The configured session options.
   *
   * @throws OrtException Thrown if the CUDA execution provider cannot be added: the ONNX Runtime
   *     on the classpath has no CUDA support, its CUDA libraries cannot be loaded, or no device
   *     answers to the configured device id. ONNX Runtime does not fall back to the CPU. The
   *     session options created for the request are closed before the exception is thrown.
   * @throws IllegalArgumentException Thrown if {@code inferenceOptions} is {@code null}, its
   *     split sizes are invalid, see {@link #validateSplitOptions(int, int)}, or it requests a GPU
   *     with a negative device id.
   * @throws UnsatisfiedLinkError Thrown if ONNX Runtime's native library cannot be loaded. If
   *     the classpath bundles no ONNX Runtime native library for the detected operating system
   *     and architecture, the error names them and points to the ONNX Runtime platforms section
   *     of the manual, followed by the loader error, which is also its cause.
   * @throws NoClassDefFoundError Thrown if ONNX Runtime's static initialization failed, in this
   *     or an earlier call, with the same guidance on a platform the classpath does not bundle.
   */
  protected static OrtSession.SessionOptions sessionOptions(final InferenceOptions inferenceOptions)
      throws OrtException {
    ParamChecks.requireNonNullArg(inferenceOptions, "inferenceOptions");
    validateSplitOptions(inferenceOptions);
    if (inferenceOptions.isGpu()) {
      ParamChecks.requireNonNegative(inferenceOptions.getGpuDeviceId(), "gpuDeviceId");
    }
    final OrtSession.SessionOptions sessionOptions =
        initializeNative(OrtSession.SessionOptions::new);
    try {
      if (inferenceOptions.getIntraOpNumThreads() > 0) {
        sessionOptions.setIntraOpNumThreads(inferenceOptions.getIntraOpNumThreads());
      }
      if (inferenceOptions.isGpu()) {
        // addCUDA needs ONNX Runtime's default logger, which exists once an environment does.
        initializeNative(OrtEnvironment::getEnvironment);
        sessionOptions.addCUDA(inferenceOptions.getGpuDeviceId());
      }
    } catch (OrtException | RuntimeException e) {
      sessionOptions.close();
      throw e;
    }
    return sessionOptions;
  }

  /**
   * Runs an ONNX Runtime operation that may load the native library, adding platform guidance
   * when it fails on a platform the classpath bundles no native library for.
   *
   * @param nativeOperation The operation to run.
   * @param <T> The result type.
   * @return The operation result.
   * @throws UnsatisfiedLinkError Thrown if the native library cannot be loaded.
   * @throws NoClassDefFoundError Thrown if ONNX Runtime's static initialization failed.
   */
  private static <T> T initializeNative(final Supplier<T> nativeOperation) {
    return initializeNative(nativeOperation,
        System.getProperty("os.name"), System.getProperty("os.arch"));
  }

  /**
   * Runs an ONNX Runtime operation, using the given platform for the failure guidance. An
   * error on a platform the classpath bundles a native library for is rethrown unchanged,
   * because its message, such as a missing system library, is the useful one. On other
   * platforms the guidance is followed by the original message, so the reason a library
   * given through {@code onnxruntime.native.path} or {@code java.library.path} failed
   * stays visible. The operation runs with the class loader of ONNX Runtime as the thread
   * context class loader, so that the shutdown hook ONNX Runtime registers on first use does not
   * keep the class loader of the calling application reachable. Package-private for tests.
   *
   * @param nativeOperation The operation to run.
   * @param osName The operating system name, as in the {@code os.name} system property.
   * @param architecture The processor architecture, as in the {@code os.arch} system property.
   * @param <T> The result type.
   * @return The operation result.
   * @throws UnsatisfiedLinkError Thrown if the native library cannot be loaded.
   * @throws NoClassDefFoundError Thrown if ONNX Runtime's static initialization failed. On a
   *     bundled platform the first failure surfaces as the original
   *     {@link ExceptionInInitializerError}.
   */
  static <T> T initializeNative(final Supplier<T> nativeOperation, final String osName,
                                final String architecture) {
    final Thread thread = Thread.currentThread();
    final ClassLoader previous = thread.getContextClassLoader();
    thread.setContextClassLoader(OrtEnvironment.class.getClassLoader());
    try {
      return nativeOperation.get();
    } catch (UnsatisfiedLinkError e) {
      if (bundlesNativeLibrary(osName, architecture)) {
        throw e;
      }
      throw withCause(
          new UnsatisfiedLinkError(unbundledPlatformMessage(osName, architecture, e)), e);
    } catch (ExceptionInInitializerError | NoClassDefFoundError e) {
      if (!isFailedInitialization(e) || bundlesNativeLibrary(osName, architecture)) {
        throw e;
      }
      throw withCause(
          new NoClassDefFoundError(unbundledPlatformMessage(osName, architecture, e)), e);
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  /**
   * Tells whether an error, or one of its causes, reports a failed static initializer or
   * native library load, as opposed to a class that is missing from the classpath.
   *
   * @param error The error to inspect.
   * @return {@code true} if the cause chain holds an {@link ExceptionInInitializerError} or an
   *     {@link UnsatisfiedLinkError}.
   */
  private static boolean isFailedInitialization(final Throwable error) {
    final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable t = error; t != null && seen.add(t); t = t.getCause()) {
      if (t instanceof ExceptionInInitializerError || t instanceof UnsatisfiedLinkError) {
        return true;
      }
    }
    return false;
  }

  /**
   * Tells whether the classpath holds the ONNX Runtime JNI library for a platform, at the
   * resource path ONNX Runtime extracts it from. The operating system and architecture names
   * are mapped to the names of the platform directories in the ONNX Runtime jars.
   * Package-private for tests.
   *
   * @param osName The operating system name, as in the {@code os.name} system property.
   * @param architecture The processor architecture, as in the {@code os.arch} system property.
   * @return {@code true} if the classpath bundles the JNI library for the platform.
   */
  static boolean bundlesNativeLibrary(final String osName, final String architecture) {
    if (osName == null || architecture == null) {
      return false;
    }
    final String os = StringUtil.toLowerCase(osName);
    final String library;
    final String platform;
    if (os.contains("mac") || os.contains("darwin")) {
      platform = "osx";
      library = "libonnxruntime4j_jni.dylib";
    } else if (os.startsWith("win")) {
      platform = "win";
      library = "onnxruntime4j_jni.dll";
    } else if (os.contains("nux")) {
      platform = "linux";
      library = "libonnxruntime4j_jni.so";
    } else {
      return false;
    }
    String arch = StringUtil.toLowerCase(architecture);
    if (arch.equals("amd64") || arch.equals("x86_64")) {
      arch = "x64";
    }
    return OrtEnvironment.class.getResource(
        "/ai/onnxruntime/native/" + platform + "-" + arch + "/" + library) != null;
  }

  /**
   * Builds the guidance for a platform the classpath bundles no native library for.
   *
   * @param osName The operating system name.
   * @param architecture The processor architecture.
   * @param cause The original error.
   * @return The diagnostic message, followed by the original error.
   */
  private static String unbundledPlatformMessage(final String osName, final String architecture,
                                                 final Throwable cause) {
    return "The ONNX Runtime on the classpath has no native library for " + osName + "/"
        + architecture + "; see ONNX Runtime platforms in the Apache OpenNLP manual for the "
        + "platforms opennlp-dl and opennlp-dl-gpu run on. Original error: " + cause;
  }

  /**
   * Sets the cause of a new error.
   *
   * @param error The new error.
   * @param cause The error it replaces.
   * @param <E> The error type.
   * @return The {@code error}.
   */
  private static <E extends Error> E withCause(final E error, final Throwable cause) {
    error.initCause(cause);
    return error;
  }

  /**
   * Loads a vocabulary {@link File} from disk. A file with an opening brace as its first
   * non-whitespace character is read as JSON, in one of two layouts: one object that maps each
   * token to a non-negative integer ID, as in {@code vocab.json}, or a Hugging Face
   * {@code tokenizer.json} of a WordPiece model, whose {@code model.vocab} object supplies the
   * tokens and whose {@code added_tokens} absent from {@code model.vocab} are added with their
   * ids. Any other file is read as plain text with one token per line, the line number being
   * the ID, as in {@code vocab.txt}. An empty line in a plain text file is skipped but still
   * counts toward the IDs of the lines after it; a line that holds only whitespace is a token.
   * A byte order mark at the start of the file is not content in either format.
   *
   * @param vocabFile The vocabulary file.
   * @return A map of vocabulary words to IDs.
   * @throws IOException Thrown if the vocabulary file cannot be opened or read.
   * @throws InvalidFormatException Thrown if a JSON vocabulary is malformed, contains a value
   *     that is not a non-negative integer, or is a {@code tokenizer.json} of another model type
   *     than WordPiece or with an added token that conflicts with the vocabulary. The message
   *     names the file and the offset, the token, or the unsupported member.
   */
  public Map<String, Integer> loadVocab(
      final File vocabFile) throws IOException {

    return readVocabFile(vocabFile).ids();
  }

  /**
   * A vocabulary read from a file or JSON text.
   *
   * @param ids The map of tokens to IDs.
   * @param lowercase The {@code normalizer.lowercase} setting of a {@code tokenizer.json}, or
   *     {@code null} if the vocabulary does not carry that setting.
   */
  record Vocabulary(Map<String, Integer> ids, Boolean lowercase) {
  }

  /**
   * Reads a vocabulary file as {@link #loadVocab(File)} does, keeping the settings of a
   * {@code tokenizer.json} that a component must agree with.
   *
   * @param vocabFile The vocabulary file.
   * @return The vocabulary.
   * @throws IOException Thrown if the vocabulary file cannot be opened or read.
   * @throws InvalidFormatException Thrown if a JSON vocabulary is malformed, has a layout that
   *     is not supported, or contains a value that is not a non-negative integer.
   */
  Vocabulary readVocabFile(final File vocabFile) throws IOException {
    final String read = Files.readString(Path.of(vocabFile.getPath()), StandardCharsets.UTF_8);
    final String content = StringUtil.stripByteOrderMark(read);

    if (content.trim().startsWith(JSON_OBJECT_START)) {
      return parseJson(vocabFile, "Vocabulary", read, this::readJsonVocab);
    }

    final Map<String, Integer> vocab =
        new HashMap<>();
    final AtomicInteger counter =
        new AtomicInteger(0);

    content.lines().forEach(line -> {
      final int id = counter.getAndIncrement();
      if (!line.isEmpty()) {
        vocab.put(line, id);
      }
    });

    return new Vocabulary(vocab, null);
  }

  /**
   * Checks that the lower casing a component is configured with agrees with the
   * {@code normalizer.lowercase} setting of its vocabulary file, so that the component encodes
   * text as the model's own tokenizer does.
   *
   * @param vocabFile The vocabulary file, named in the message.
   * @param vocabulary The vocabulary read from it.
   * @param lowerCase {@code true} if the component lower cases text, {@code false} otherwise.
   * @throws InvalidFormatException Thrown if the file sets {@code normalizer.lowercase} to the
   *     other value.
   */
  void requireLowerCase(final File vocabFile, final Vocabulary vocabulary,
      final boolean lowerCase) throws InvalidFormatException {
    final Boolean lowercase = vocabulary.lowercase();
    if (lowercase != null && lowercase != lowerCase) {
      throw new InvalidFormatException("Vocabulary file " + vocabFile.getName()
          + " sets normalizer.lowercase to " + lowercase
          + ", but the component is configured with lowerCase " + lowerCase);
    }
  }

  /**
   * Parses JSON text read from a file, naming the file when the text is rejected.
   *
   * @param file The file the text was read from, named in the message.
   * @param fileKind The kind of file, such as {@code Vocabulary}, that starts the message.
   * @param json The JSON text.
   * @param parser The parser, which throws {@link IllegalArgumentException} for text it rejects.
   * @param <T> The type of the parsed value.
   * @return The parsed value.
   * @throws InvalidFormatException Thrown if {@code parser} rejects the text. The message names
   *     the file and repeats the parser's message.
   * @throws IllegalArgumentException Thrown if {@code file}, {@code fileKind}, {@code json} or
   *     {@code parser} is {@code null}.
   */
  @Internal(since = "3.0.0")
  protected static <T> T parseJson(final File file, final String fileKind, final String json,
                                   final Function<String, T> parser)
      throws InvalidFormatException {
    ParamChecks.requireNonNullArg(file, "file");
    ParamChecks.requireNonNullArg(fileKind, "fileKind");
    ParamChecks.requireNonNullArg(json, "json");
    ParamChecks.requireNonNullArg(parser, "parser");
    try {
      return parser.apply(json);
    } catch (IllegalArgumentException e) {
      throw new InvalidFormatException(
          fileKind + " file " + file.getName() + ": " + e.getMessage(), e);
    }
  }

  /**
   * Creates a {@link WordpieceTokenizer} that uses the
   * appropriate special tokens based on the vocabulary.
   * If the vocabulary contains RoBERTa-style tokens,
   * those are used. Otherwise, the BERT defaults are
   * used.
   *
   * @param vocab The vocabulary map.
   * @return A configured {@link WordpieceTokenizer}.
   * @throws IllegalArgumentException Thrown if the vocabulary has the RoBERTa classification
   *     and separator tokens but no unknown token.
   * @deprecated Not used by this class; components encode text with
   *     {@link #encodeTokens(CharSequence)}.
   */
  @Deprecated(since = "3.0.0", forRemoval = true)
  protected WordpieceTokenizer createTokenizer(
      final Map<String, Integer> vocab) {

    return createWordpieceTokenizer(vocab);
  }

  /**
   * Creates a {@link WordpieceTokenizer} with the special tokens that
   * {@link #specialTokens(Map)} selects for {@code vocab}.
   *
   * @param vocab The vocabulary map.
   * @return A configured {@link WordpieceTokenizer}.
   * @throws IllegalArgumentException Thrown if the vocabulary has the RoBERTa classification
   *     and separator tokens but no unknown token.
   */
  static WordpieceTokenizer createWordpieceTokenizer(
      final Map<String, Integer> vocab) {
    final SpecialTokens special = specialTokens(vocab);
    return new WordpieceTokenizer(vocab.keySet(), special.cls(), special.sep(), special.unk());
  }

  /**
   * Builds the BERT encoder, selecting RoBERTa special tokens when present and BERT defaults
   * otherwise.
   *
   * @param vocab     The vocabulary map.
   * @param lowerCase {@code true} for uncased models, {@code false} for cased models.
   * @return A configured {@link WordpieceEncoder}.
   * @throws IllegalArgumentException Thrown if {@code vocab} is {@code null} or the selected
   *     special tokens are not all present in it.
   */
  static WordpieceEncoder createWordpieceEncoder(
      final Map<String, Integer> vocab, final boolean lowerCase) {
    ParamChecks.requireNonNullArg(vocab, "vocab");
    final SpecialTokens special = specialTokens(vocab);
    return new WordpieceEncoder(vocab, lowerCase, special.cls(), special.sep(), special.unk());
  }

  /**
   * {@return the vocabulary id of the padding token} The padding token is {@code <pad>} for a
   * RoBERTa vocabulary and {@code [PAD]} otherwise.
   *
   * @throws IllegalArgumentException Thrown if the vocabulary has no padding token, or if it has
   *     the RoBERTa classification and separator tokens but no unknown token.
   */
  @Internal(since = "3.0.0")
  protected long padTokenId() {
    final String padToken = specialTokens(vocab).pad();
    final Integer id = vocab.get(padToken);
    if (id == null) {
      throw new IllegalArgumentException("Padding needs a " + padToken
          + " token, but the vocabulary has none.");
    }
    return id;
  }

  /**
   * {@return whether the vocabulary has the padding token that {@link #padTokenId()} reads}
   *
   * @throws IllegalArgumentException Thrown if the vocabulary has the RoBERTa classification and
   *     separator tokens but no unknown token.
   */
  @Internal(since = "3.0.0")
  protected boolean hasPadToken() {
    return vocab.containsKey(specialTokens(vocab).pad());
  }

  /**
   * The classification, separator, unknown and padding tokens of a vocabulary.
   *
   * @param cls The classification token.
   * @param sep The separator token.
   * @param unk The unknown token.
   * @param pad The padding token.
   */
  private record SpecialTokens(String cls, String sep, String unk, String pad) {
  }

  /**
   * Selects the special tokens for a vocabulary: the RoBERTa tokens if the vocabulary has the
   * RoBERTa classification and separator tokens, the BERT tokens otherwise.
   *
   * @param vocab The vocabulary map.
   * @return The special tokens.
   * @throws IllegalArgumentException Thrown if the vocabulary has the RoBERTa classification
   *     and separator tokens but no unknown token.
   */
  private static SpecialTokens specialTokens(final Map<String, Integer> vocab) {
    if (vocab.containsKey(WordpieceTokenizer.ROBERTA_CLS_TOKEN)
        && vocab.containsKey(WordpieceTokenizer.ROBERTA_SEP_TOKEN)) {
      return new SpecialTokens(WordpieceTokenizer.ROBERTA_CLS_TOKEN,
          WordpieceTokenizer.ROBERTA_SEP_TOKEN, resolveUnknownToken(vocab), ROBERTA_PAD_TOKEN);
    }
    return new SpecialTokens(WordpieceTokenizer.BERT_CLS_TOKEN,
        WordpieceTokenizer.BERT_SEP_TOKEN, WordpieceTokenizer.BERT_UNK_TOKEN, BERT_PAD_TOKEN);
  }

  /**
   * Runs the model on one token window and returns its first output. The input tensors are
   * closed before this method returns.
   *
   * @param tokens The encoded token window.
   * @param settings The settings that decide whether the {@value #ATTENTION_MASK} and
   *     {@value #TOKEN_TYPE_IDS} inputs are passed.
   * @return The value of the first model output, copied into Java arrays.
   * @throws IllegalArgumentException Thrown if {@code tokens} or {@code settings} is
   *     {@code null}.
   * @throws IllegalStateException Thrown if the model cannot be run, with the failure as cause.
   */
  @Internal(since = "3.0.0")
  protected final Object runModel(final Tokens tokens, final InferenceSettings settings) {
    ParamChecks.requireNonNullArg(tokens, "tokens");
    ParamChecks.requireNonNullArg(settings, "settings");
    // At most three inputs (ids, attention mask, token type ids), so size for exactly that.
    final Map<String, OnnxTensor> inputs = HashMap.newHashMap(3);
    try {
      inputs.put(INPUT_IDS, tensor(tokens.ids()));
      if (settings.includeAttentionMask()) {
        inputs.put(ATTENTION_MASK, tensor(tokens.mask()));
      }
      if (settings.includeTokenTypeIds()) {
        inputs.put(TOKEN_TYPE_IDS, tensor(tokens.types()));
      }
      return withSession(s -> {
        // getValue() copies the tensor into Java arrays, so the result can be closed safely.
        try (OrtSession.Result result = s.run(inputs)) {
          return result.get(0).getValue();
        }
      });
    } catch (OrtException | RuntimeException ex) {
      throw new IllegalStateException("Unable to run the ONNX model: " + ex.getMessage(), ex);
    } finally {
      inputs.values().forEach(OnnxTensor::close);
    }
  }

  /**
   * Runs a unit of work against the ONNX session. {@link #close()} waits for the work to finish
   * before it frees the session, so every {@link OrtSession#run} must go through this method.
   *
   * @param call The work to run.
   * @param <T> The type of the result.
   * @return The result of {@code call}.
   * @throws IllegalStateException Thrown if this instance is closed.
   * @throws OrtException Thrown if {@code call} throws it.
   */
  @Internal(since = "3.1.0")
  protected final <T> T withSession(final SessionCall<T> call) throws OrtException {
    final Lock lock = sessionLock.readLock();
    lock.lock();
    try {
      if (closed.get()) {
        throw new IllegalStateException("The ONNX session is closed.");
      }
      return call.call(session);
    } finally {
      lock.unlock();
    }
  }

  /**
   * Creates a tensor of shape {@code [1, values.length]} from one model input row.
   *
   * @param values The input row.
   * @return The tensor.
   * @throws OrtException Thrown if the tensor cannot be created.
   */
  private OnnxTensor tensor(final long[] values) throws OrtException {
    return OnnxTensor.createTensor(env, LongBuffer.wrap(values), new long[] {1, values.length});
  }

  /**
   * Encodes text as the inputs consumed by a BERT model: the piece strings, their vocabulary
   * ids, an attention mask of ones, and single-segment token types.
   *
   * @param text The text to encode; must not be {@code null}.
   * @return The encoded pieces, ids, attention mask, and token types.
   * @throws IllegalArgumentException Thrown if {@code text} is {@code null}.
   */
  protected final Tokens encodeTokens(CharSequence text) {
    final List<SubwordPiece> pieces = tokenizer.encode(text);
    final String[] tokens = new String[pieces.size()];
    final long[] ids = new long[pieces.size()];
    final long[] mask = new long[pieces.size()];
    final long[] types = new long[pieces.size()];
    for (int i = 0; i < pieces.size(); i++) {
      final SubwordPiece piece = pieces.get(i);
      tokens[i] = piece.piece();
      ids[i] = piece.id();
    }
    Arrays.fill(mask, 1);
    return new Tokens(tokens, ids, mask, types);
  }

  /**
   * Resolves the unknown token of a RoBERTa-style vocabulary. The RoBERTa
   * token {@link WordpieceTokenizer#ROBERTA_UNK_TOKEN} is preferred; vocabularies
   * mixing conventions may instead contain {@link WordpieceTokenizer#BERT_UNK_TOKEN}.
   * An unknown token that is absent from the vocabulary must never be selected, as
   * the tokenizer would emit tokens that later fail the token-to-id mapping.
   *
   * @param vocab The vocabulary map.
   * @return The unknown token present in the vocabulary.
   * @throws IllegalArgumentException Thrown if the vocabulary contains neither
   *     supported unknown token.
   */
  private static String resolveUnknownToken(final Map<String, Integer> vocab) {
    if (vocab.containsKey(WordpieceTokenizer.ROBERTA_UNK_TOKEN)) {
      return WordpieceTokenizer.ROBERTA_UNK_TOKEN;
    }
    if (vocab.containsKey(WordpieceTokenizer.BERT_UNK_TOKEN)) {
      return WordpieceTokenizer.BERT_UNK_TOKEN;
    }
    throw new IllegalArgumentException(
        "The vocabulary contains neither '" + WordpieceTokenizer.ROBERTA_UNK_TOKEN
            + "' nor '" + WordpieceTokenizer.BERT_UNK_TOKEN + "' as an unknown token.");
  }

  /**
   * Resolves the effective lower casing behavior from the
   * given {@link InferenceOptions}.
   *
   * @param options The {@link InferenceOptions} to consult.
   * @param componentDefault The default to apply if the option is not set.
   * @return The effective lower casing behavior.
   * @throws IllegalArgumentException Thrown if {@code options} is {@code null}.
   */
  protected static boolean resolveLowerCase(
      final InferenceOptions options, final boolean componentDefault) {
    ParamChecks.requireNonNullArg(options, "options");
    return options.getLowerCase() != null ? options.getLowerCase() : componentDefault;
  }

  /**
   * Validates the document splitting options used by tokenizers that split long inputs.
   *
   * @param options The inference options to validate.
   * @throws IllegalArgumentException Thrown if the split settings cannot make progress.
   */
  protected static void validateSplitOptions(final InferenceOptions options) {
    ParamChecks.requireNonNullArg(options, "options");
    validateSplitOptions(options.getDocumentSplitSize(), options.getSplitOverlapSize());
  }

  /**
   * Validates the document splitting values used by tokenizers that split long inputs.
   *
   * @param documentSplitSize The number of tokens per split.
   * @param splitOverlapSize The number of tokens to overlap between adjacent splits.
   * @throws IllegalArgumentException Thrown if the split settings cannot make progress.
   */
  protected static void validateSplitOptions(final int documentSplitSize, final int splitOverlapSize) {
    if (documentSplitSize <= 0) {
      throw new IllegalArgumentException("The documentSplitSize must be greater than zero.");
    }
    if (splitOverlapSize < 0) {
      throw new IllegalArgumentException("The splitOverlapSize must not be negative.");
    }
    if (splitOverlapSize >= documentSplitSize) {
      throw new IllegalArgumentException(
          "The splitOverlapSize must be smaller than documentSplitSize.");
    }
  }

  /**
   * Unicode-aware whitespace. Input is tokenized on the full Unicode {@code White_Space} set
   * rather than the six ASCII characters Java's {@code \s} recognizes.
   */
  @Internal(since = "3.0.0")
  protected static final CharClass WHITESPACE = CharClass.whitespace();

  /** Unicode dashes (excluding the mathematical minus signs), used for optional input folding. */
  @Internal(since = "3.0.0")
  protected static final CharClass DASHES = CharClass.dashes();

  /**
   * Optionally folds Unicode whitespace and/or dashes in the input to their ASCII forms before
   * inference, returning just the folded text. This is suitable for callers that do not map model
   * output back to character offsets, such as whole-document classification. When the result must
   * be mapped back to the original text (for example to report entity spans), use
   * {@link #normalizeInputAligned(String, boolean, boolean)} instead, which also returns an
   * {@link Alignment} that stays correct even when a fold changes the string length.
   *
   * @param text The input text.
   * @param normalizeWhitespace Whether to fold whitespace to ASCII spaces.
   * @param normalizeDashes Whether to fold dashes to the ASCII hyphen.
   * @return The optionally normalized text.
   */
  @Internal(since = "3.0.0")
  protected static String normalizeInput(final String text, final boolean normalizeWhitespace,
                                         final boolean normalizeDashes) {
    String result = text;
    if (normalizeWhitespace) {
      result = WHITESPACE.normalize(result).toString();
    }
    if (normalizeDashes) {
      result = DASHES.normalize(result).toString();
    }
    return result;
  }

  /**
   * Like {@link #normalizeInput(String, boolean, boolean)} but also produces an {@link Alignment}
   * from the folded text back to {@code text}, so model output positions map to original character
   * offsets even when a fold changes the string length, as a supplementary-plane dash does.
   *
   * @param text The input text.
   * @param normalizeWhitespace Whether to fold whitespace to ASCII spaces.
   * @param normalizeDashes Whether to fold dashes to the ASCII hyphen.
   * @return The optionally normalized text paired with its alignment back to {@code text}.
   */
  @Internal(since = "3.0.0")
  protected static AlignedText normalizeInputAligned(final String text,
      final boolean normalizeWhitespace, final boolean normalizeDashes) {
    // Each enabled fold's alignment is composed with the running one.
    AlignedText result = identityAligned(text, text);
    if (normalizeWhitespace) {
      result = result.andThen(WHITESPACE.normalizeAligned(result.normalized()));
    }
    if (normalizeDashes) {
      result = result.andThen(DASHES.normalizeAligned(result.normalized()));
    }
    return result;
  }

  // An AlignedText whose alignment is the identity, for the case where no length-changing fold was
  // applied so the folded text has the same length and offsets as the original.
  private static AlignedText identityAligned(final String original, final String normalized) {
    final Alignment alignment = new Alignment.Builder(normalized.length())
        .equal(normalized.length()).build(normalized.length());
    return new AlignedText(original, normalized, alignment);
  }

  /**
   * Splits {@code text} on Unicode whitespace and groups the resulting tokens into overlapping
   * chunks, each rejoined with single ASCII spaces, ready for WordPiece tokenization. The split
   * uses the Unicode {@code White_Space} set, so spacing such as a no-break space or the
   * ideographic space is recognized, and it yields no empty tokens from leading, trailing, or
   * repeated whitespace.
   *
   * @param text The input text.
   * @param documentSplitSize The maximum number of whitespace tokens per chunk.
   * @param splitOverlapSize The number of tokens shared between consecutive chunks.
   * @return The chunk strings, in order.
   * @throws IllegalArgumentException Thrown if the split settings cannot make progress, see
   *     {@link #validateSplitOptions(int, int)}.
   */
  @Internal(since = "3.0.0")
  protected static List<String> whitespaceChunks(final String text, final int documentSplitSize,
                                                 final int splitOverlapSize) {
    final List<TextChunk> chunks = whitespaceChunkSpans(text, documentSplitSize, splitOverlapSize);
    final List<String> groups = new ArrayList<>(chunks.size());
    for (final TextChunk chunk : chunks) {
      groups.add(chunk.text());
    }
    return groups;
  }

  /**
   * Like {@link #whitespaceChunks(String, int, int)} but also carries each chunk's character span
   * in {@code text}, so a chunk can be decoded bounded to the region it covers and overlapping
   * chunks yield overlapping candidate spans rather than silently dropping a boundary entity.
   *
   * @param text The input text.
   * @param documentSplitSize The maximum number of whitespace tokens per chunk.
   * @param splitOverlapSize The number of tokens shared between consecutive chunks.
   * @return The chunks, in order, each with its character span in {@code text}.
   * @throws IllegalArgumentException Thrown if the split settings cannot make progress, see
   *     {@link #validateSplitOptions(int, int)}.
   */
  @Internal(since = "3.0.0")
  protected static List<TextChunk> whitespaceChunkSpans(final String text,
      final int documentSplitSize, final int splitOverlapSize) {
    final List<Span> tokenSpans = WHITESPACE.splitSpans(text);
    final List<TextChunk> chunks = new ArrayList<>();
    for (final ChunkRange range : chunkRanges(tokenSpans.size(), documentSplitSize,
        splitOverlapSize)) {
      final StringBuilder rejoined = new StringBuilder();
      for (int i = range.start(); i < range.end(); i++) {
        if (i > range.start()) {
          rejoined.append(' ');
        }
        rejoined.append(text, tokenSpans.get(i).getStart(), tokenSpans.get(i).getEnd());
      }
      final int start = tokenSpans.get(range.start()).getStart();
      final int end = tokenSpans.get(range.end() - 1).getEnd();
      chunks.add(new TextChunk(rejoined.toString(), start, end));
    }
    return chunks;
  }

  /**
   * Splits a token sequence into overlapping chunk ranges.
   *
   * @param tokenCount The number of tokens to split.
   * @param documentSplitSize The number of tokens per split.
   * @param splitOverlapSize The number of tokens to overlap between adjacent splits.
   * @return The chunk ranges to process.
   * @throws IllegalArgumentException Thrown if the token count is negative or the split settings
   *     cannot make progress.
   */
  @Internal(since = "3.0.0")
  protected static List<ChunkRange> chunkRanges(final int tokenCount, final int documentSplitSize,
                                                final int splitOverlapSize) {
    if (tokenCount < 0) {
      throw new IllegalArgumentException("The tokenCount must not be negative.");
    }
    validateSplitOptions(documentSplitSize, splitOverlapSize);

    final List<ChunkRange> ranges = new ArrayList<>();
    int start = 0;
    while (start < tokenCount) {
      final int end = Math.min(start + documentSplitSize, tokenCount);
      ranges.add(new ChunkRange(start, end));
      start = end == tokenCount ? end : end - splitOverlapSize;
    }
    return List.copyOf(ranges);
  }

  /**
   * Reads a JSON vocabulary in one of two layouts: a {@code vocab.json} object that maps each
   * token to its ID, or a {@code tokenizer.json} of a WordPiece model, recognized by a
   * {@code model} object with a string {@code type}, whose {@code model.vocab} object supplies
   * the tokens and whose {@code added_tokens} entries absent from {@code model.vocab} are added
   * with their ids. Keys are decoded from their escapes, and a later entry for the same token
   * overwrites an earlier one.
   *
   * @param json The JSON text of the vocabulary.
   * @return The vocabulary, with the {@code normalizer.lowercase} setting of a
   *     {@code tokenizer.json}.
   * @throws IllegalArgumentException Thrown if the text is not a single well-formed JSON object,
   *     if a value of the vocabulary object is not a non-negative integer that fits into an
   *     {@code int}, if a {@code tokenizer.json} is not that of a WordPiece model with the
   *     {@code ##} continuing subword prefix and a {@code model.vocab} object, or if an added
   *     token is malformed or conflicts with another token or id. The message names the offset,
   *     the token, or the unsupported member.
   */
  Vocabulary readJsonVocab(final String json) {
    final List<JsonScan.Member> document = JsonScan.document(json);
    final JsonScan.Member model = JsonScan.member(document, TOKENIZER_MODEL_KEY);
    if (model != null && JsonScan.isObject(json, model)) {
      final List<JsonScan.Member> modelMembers = JsonScan.members(json, model.valueStart());
      final JsonScan.Member type = JsonScan.member(modelMembers, TOKENIZER_TYPE_KEY);
      if (type != null && JsonScan.isString(json, type)) {
        final Map<String, Integer> vocab =
            tokenizerVocab(json, modelMembers, JsonScan.stringValue(json, type));
        addTokens(json, document, vocab);
        return new Vocabulary(vocab, lowercaseSetting(json, document));
      }
    }
    final Map<String, Integer> vocab = new HashMap<>();
    for (JsonScan.Member member : document) {
      vocab.put(member.key(), JsonScan.nonNegativeIntValue(json, member));
    }
    return new Vocabulary(vocab, null);
  }

  /**
   * Reads the vocabulary of the {@code model} object of a {@code tokenizer.json}.
   *
   * @param json The JSON text.
   * @param model The members of the {@code model} object.
   * @param type The value of {@code model.type}.
   * @return A map of the tokens of {@code model.vocab} to their IDs.
   * @throws IllegalArgumentException Thrown if {@code type} is not {@code WordPiece}, if
   *     {@code model.continuing_subword_prefix} is present and not {@code ##}, if
   *     {@code model.vocab} is missing or not an object, or if a value of it is not a
   *     non-negative integer that fits into an {@code int}.
   */
  private Map<String, Integer> tokenizerVocab(final String json,
      final List<JsonScan.Member> model, final String type) {
    if (!WORDPIECE_MODEL_TYPE.equals(type)) {
      throw new IllegalArgumentException("Unsupported tokenizer.json: only WordPiece models"
          + " are supported, found model.type \"" + type + "\"");
    }
    final JsonScan.Member prefix = JsonScan.member(model, TOKENIZER_SUBWORD_PREFIX_KEY);
    if (prefix != null) {
      final String found = JsonScan.isString(json, prefix) ? JsonScan.stringValue(json, prefix)
          : json.substring(prefix.valueStart(), prefix.valueEnd());
      if (!WORDPIECE_SUBWORD_PREFIX.equals(found)) {
        throw new IllegalArgumentException("Unsupported tokenizer.json:"
            + " model.continuing_subword_prefix must be \"##\", found " + found);
      }
    }
    final JsonScan.Member vocab = JsonScan.member(model, TOKENIZER_VOCAB_KEY);
    if (vocab == null) {
      throw new IllegalArgumentException("Unsupported tokenizer.json: model.vocab is missing");
    }
    if (!JsonScan.isObject(json, vocab)) {
      throw new IllegalArgumentException(
          "Unsupported tokenizer.json: model.vocab must be an object that maps tokens to ids");
    }
    final Map<String, Integer> ids = new HashMap<>();
    for (JsonScan.Member member : JsonScan.members(json, vocab.valueStart())) {
      ids.put(member.key(), JsonScan.nonNegativeIntValue(json, member));
    }
    return ids;
  }

  /**
   * Reads the {@code normalizer.lowercase} setting of a {@code tokenizer.json}.
   *
   * @param json The JSON text.
   * @param document The members of the top-level object.
   * @return The setting, or {@code null} if there is no {@code normalizer} object or it has no
   *     {@code lowercase} member.
   * @throws IllegalArgumentException Thrown if the setting is neither {@code true} nor
   *     {@code false}.
   */
  private Boolean lowercaseSetting(final String json,
      final List<JsonScan.Member> document) {
    final JsonScan.Member normalizer = JsonScan.member(document, TOKENIZER_NORMALIZER_KEY);
    if (normalizer == null || !JsonScan.isObject(json, normalizer)) {
      return null;
    }
    final JsonScan.Member lowercase = JsonScan.member(
        JsonScan.members(json, normalizer.valueStart()), TOKENIZER_LOWERCASE_KEY);
    if (lowercase == null) {
      return null;
    }
    return JsonScan.booleanValue(json, lowercase);
  }

  /**
   * Adds the entries of the {@code added_tokens} list of a {@code tokenizer.json} to a
   * vocabulary. An entry whose token the vocabulary already maps to the same id is left as it
   * is.
   *
   * @param json The JSON text.
   * @param document The members of the top-level object.
   * @param vocab The vocabulary read from {@code model.vocab}, extended in place.
   * @throws IllegalArgumentException Thrown if {@code added_tokens} is present and not a list,
   *     if an entry is not an object with a string {@code content} and a non-negative integer
   *     {@code id}, or if an entry conflicts with the vocabulary: its token has another id
   *     there, or its id belongs to another token.
   */
  private void addTokens(final String json, final List<JsonScan.Member> document,
      final Map<String, Integer> vocab) {
    final JsonScan.Member addedTokens = JsonScan.member(document, TOKENIZER_ADDED_TOKENS_KEY);
    if (addedTokens == null) {
      return;
    }
    if (!JsonScan.isArray(json, addedTokens)) {
      throw new IllegalArgumentException("Unsupported tokenizer.json: added_tokens must be a list");
    }
    Map<Integer, String> tokensById = null;
    for (JsonScan.Member entry : JsonScan.elements(json, addedTokens.valueStart())) {
      final String where = "added_tokens[" + entry.key() + "]";
      if (!JsonScan.isObject(json, entry)) {
        throw new IllegalArgumentException(
            "Unsupported tokenizer.json: " + where + " must be an object");
      }
      final List<JsonScan.Member> fields = JsonScan.members(json, entry.valueStart());
      final JsonScan.Member content = JsonScan.member(fields, TOKENIZER_CONTENT_KEY);
      final JsonScan.Member id = JsonScan.member(fields, TOKENIZER_ID_KEY);
      if (content == null || id == null) {
        throw new IllegalArgumentException("Unsupported tokenizer.json: " + where
            + " must have \"content\" and \"id\"");
      }
      final String token = JsonScan.stringValue(json, content);
      final int tokenId = JsonScan.nonNegativeIntValue(json, id);
      final Integer known = vocab.get(token);
      if (known != null) {
        if (known != tokenId) {
          throw new IllegalArgumentException("Unsupported tokenizer.json: added token \"" + token
              + "\" has id " + tokenId + " but the vocabulary maps it to " + known);
        }
        continue;
      }
      if (tokensById == null) {
        tokensById = new HashMap<>();
        for (Map.Entry<String, Integer> e : vocab.entrySet()) {
          tokensById.put(e.getValue(), e.getKey());
        }
      }
      final String holder = tokensById.putIfAbsent(tokenId, token);
      if (holder != null) {
        throw new IllegalArgumentException("Unsupported tokenizer.json: added token \"" + token
            + "\" has id " + tokenId + " but the vocabulary maps \"" + holder + "\" to it");
      }
      vocab.put(token, tokenId);
    }
  }

  /**
   * Closes the ONNX {@link OrtSession} owned by this instance, then the
   * {@link OrtSession.SessionOptions} that session was created with.
   *
   * <p>The {@link OrtEnvironment} is deliberately <b>not</b> closed:
   * {@link OrtEnvironment#getEnvironment()} returns a process-wide singleton shared by
   * every deep-learning component, so closing it here would tear down the environment
   * other live components still depend on.</p>
   *
   * <p>This method is idempotent: once the session and its options are freed, calling
   * {@code close()} again is a no-op. {@link OrtSession#close()} and
   * {@link OrtSession.SessionOptions#close()} are only invoked once, the session first.
   * ONNX Runtime requires the options to stay open until every session created with them
   * is closed.</p>
   *
   * <p>Inference that is already running when this method is called finishes first, and
   * inference started afterwards fails with an {@link IllegalStateException}. If running
   * inference does not finish within {@value #CLOSE_TIMEOUT_SECONDS} seconds, or the waiting
   * thread is interrupted, the session and its options are left open and a warning is logged,
   * because freeing the session during a run can crash the JVM. Calling {@code close()} again
   * once the run has finished frees them.</p>
   *
   * @throws OrtException Thrown if closing the session fails in the native layer. Closing
   *     the session options is still attempted. If that also fails, the options exception
   *     is attached with {@link Throwable#addSuppressed(Throwable)}.
   * @throws RuntimeException Thrown if closing the session fails with an unchecked
   *     exception. That exception is rethrown, and a failure from closing the session
   *     options is attached with {@link Throwable#addSuppressed(Throwable)}. Also thrown
   *     if closing the session options fails and closing the session did not.
   */
  @Override
  public void close() throws OrtException {
    closed.set(true);
    final Lock lock = sessionLock.writeLock();
    try {
      if (!lock.tryLock(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        // The options must stay open while the session is, so neither is closed.
        logger.warn("Inference was still running after {} s; the ONNX session is left open.",
            CLOSE_TIMEOUT_SECONDS);
        return;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      logger.warn("Interrupted while waiting for inference to finish; "
          + "the ONNX session is left open.");
      return;
    }
    try {
      if (released) {
        return;
      }
      released = true;
      Exception sessionFailure = null;
      try {
        closeOwnedSession();
      } catch (OrtException | RuntimeException failure) {
        sessionFailure = failure;
      }
      try {
        closeOwnedSessionOptions();
      } catch (RuntimeException optionsFailure) {
        if (sessionFailure != null) {
          sessionFailure.addSuppressed(optionsFailure);
        } else {
          sessionFailure = optionsFailure;
        }
      }
      if (sessionFailure instanceof OrtException ortException) {
        throw ortException;
      }
      if (sessionFailure instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Closes the ONNX session owned by this instance.
   *
   * @throws OrtException Thrown if closing the session fails in the native layer.
   */
  private void closeOwnedSession() throws OrtException {
    if (session != null) {
      session.close();
    }
  }

  /** Closes the session options owned by this instance. */
  private void closeOwnedSessionOptions() {
    if (ownedSessionOptions != null) {
      ownedSessionOptions.close();
    }
  }

  /**
   * Converts model scores into a probability distribution with a softmax that subtracts the
   * largest score before exponentiating, so large finite scores do not overflow.
   *
   * <p>Non-finite scores follow one rule: if any score is {@code +Infinity}, those entries share
   * the probability mass equally and all others get {@code 0}. Otherwise {@code NaN} scores are
   * left out of the normalization and get {@code NaN}, and {@code -Infinity} scores get
   * {@code 0}. If no score is finite or {@code +Infinity}, every entry gets
   * {@code 1 / scores.length}.</p>
   *
   * @param scores The raw model scores. Must not be {@code null}.
   * @return The probabilities, in the order of {@code scores}.
   * @throws IllegalArgumentException Thrown if {@code scores} is {@code null}.
   */
  @Internal(since = "3.0.0")
  protected static double[] softmaxProbabilities(final float[] scores) {
    ParamChecks.requireNonNullArg(scores, "scores");

    final ScoreSummary summary = summarize(scores);
    final double[] probabilities = new double[scores.length];
    if (summary.isDegenerate()) {
      for (int i = 0; i < scores.length; i++) {
        probabilities[i] = degenerateProbability(scores[i], scores.length, summary);
      }
      return probabilities;
    }
    // Keep each exp(score - max) in the output and divide in place, so exp runs once per score.
    double denominator = 0d;
    for (int i = 0; i < scores.length; i++) {
      final double scaled = Math.exp(scores[i] - summary.max());
      probabilities[i] = scaled;
      if (!Float.isNaN(scores[i])) {
        denominator += scaled;
      }
    }
    for (int i = 0; i < scores.length; i++) {
      probabilities[i] /= denominator;
    }
    return probabilities;
  }

  /**
   * Computes the probability of one entry of
   * {@link #softmaxProbabilities(float[])} without allocating the full distribution.
   *
   * @param scores The raw model scores. Must not be {@code null}.
   * @param index The index of the score whose probability is returned. Must be a valid index
   *     into {@code scores}.
   * @return The probability at {@code index}, following the non-finite score rule of
   *     {@link #softmaxProbabilities(float[])}.
   * @throws IllegalArgumentException Thrown if {@code scores} is {@code null} or {@code index}
   *     is out of range.
   */
  @Internal(since = "3.0.0")
  protected static double softmaxProbability(final float[] scores, final int index) {
    ParamChecks.requireNonNullArg(scores, "scores");
    if (index < 0 || index >= scores.length) {
      throw new IllegalArgumentException("The index " + index
          + " is out of range for " + scores.length + " scores.");
    }

    final ScoreSummary summary = summarize(scores);
    if (summary.isDegenerate()) {
      return degenerateProbability(scores[index], scores.length, summary);
    }
    double denominator = 0d;
    for (final float score : scores) {
      if (!Float.isNaN(score)) {
        denominator += Math.exp(score - summary.max());
      }
    }
    return Math.exp(scores[index] - summary.max()) / denominator;
  }

  /**
   * The two facts about a score array that decide the softmax rule: how many scores are
   * {@code +Infinity}, and the largest score that is neither {@code NaN} nor {@code +Infinity}.
   *
   * @param positiveInfinityCount The number of {@code +Infinity} scores.
   * @param max The largest other score, or {@code -Infinity} if there is none.
   */
  private record ScoreSummary(int positiveInfinityCount, double max) {

    /**
     * @return {@code true} if the distribution is decided without exponentials, because a
     *     score is {@code +Infinity} or no score is finite.
     */
    boolean isDegenerate() {
      return positiveInfinityCount > 0 || max == Double.NEGATIVE_INFINITY;
    }
  }

  /**
   * Gathers the {@link ScoreSummary} of {@code scores} in one pass.
   *
   * @param scores The raw model scores.
   * @return The summary.
   */
  private static ScoreSummary summarize(final float[] scores) {
    int positiveInfinityCount = 0;
    double max = Double.NEGATIVE_INFINITY;
    for (final float score : scores) {
      if (score == Float.POSITIVE_INFINITY) {
        positiveInfinityCount++;
      } else if (!Float.isNaN(score) && score > max) {
        max = score;
      }
    }
    return new ScoreSummary(positiveInfinityCount, max);
  }

  /**
   * Applies the softmax rule of {@link #softmaxProbabilities(float[])} to one score of a
   * degenerate distribution, see {@link ScoreSummary#isDegenerate()}.
   *
   * @param score The score to normalize.
   * @param length The number of scores.
   * @param summary The summary of all scores.
   * @return The probability of {@code score}.
   */
  private static double degenerateProbability(final float score, final int length,
                                              final ScoreSummary summary) {
    if (summary.positiveInfinityCount() > 0) {
      return score == Float.POSITIVE_INFINITY ? 1d / summary.positiveInfinityCount() : 0d;
    }
    return 1d / length;
  }

  /**
   * Validates that a parameter is not {@code null}.
   *
   * @param value The parameter value to validate.
   * @param name The parameter name used in the exception message.
   * @throws IllegalArgumentException Thrown if {@code value} is {@code null}.
   * @deprecated Use {@link ParamChecks#requireNonNullArg(Object, String)} instead.
   */
  @Deprecated(since = "3.0.0", forRemoval = true)
  protected static void requireNonNullArg(Object value, String name) {
    ParamChecks.requireNonNullArg(value, name);
  }
}
