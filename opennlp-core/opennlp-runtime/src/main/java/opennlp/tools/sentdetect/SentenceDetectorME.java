/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.tools.sentdetect;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import opennlp.tools.commons.ThreadSafe;
import opennlp.tools.dictionary.Dictionary;
import opennlp.tools.ml.ArrayMath;
import opennlp.tools.ml.EventTrainer;
import opennlp.tools.ml.Probabilistic;
import opennlp.tools.ml.TrainerFactory;
import opennlp.tools.ml.model.Event;
import opennlp.tools.ml.model.MaxentModel;
import opennlp.tools.models.ModelType;
import opennlp.tools.sentdetect.lang.Factory;
import opennlp.tools.util.DownloadUtil;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.OwnerOrPerThreadState;
import opennlp.tools.util.Span;
import opennlp.tools.util.StringList;
import opennlp.tools.util.StringUtil;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.normalizer.CharClass;

/**
 * A sentence detector for splitting up raw text into sentences.
 * <p>
 * A maximum entropy model is used to evaluate end-of-sentence characters in a
 * string to determine if they signify the end of a sentence.
 * <p>
 * A sentence detector instance is thread-safe. One instance can be shared across multiple threads to save
 * memory.
 * <p>
 * <b>Note:</b> In container environments with classloader isolation (e.g. Jakarta EE), ensure instances do
 * not outlive the application's lifecycle, as underlying components use {@link ThreadLocal} state that may
 * pin the classloader.
 */
@ThreadSafe
public class SentenceDetectorME implements SentenceDetector, Probabilistic {

  /**
   * Constant indicates a sentence split.
   */
  public static final String SPLIT = "s";

  /**
   * Constant indicates no sentence split.
   */
  public static final String NO_SPLIT = "n";

  /**
   * The maximum entropy model to use to evaluate contexts.
   */
  private final MaxentModel model;

  /**
   * The feature context generator.
   */
  private final SDContextGenerator cgen;

  /**
   * The {@link EndOfSentenceScanner} to use when scanning for end of sentence offsets.
   */
  private final EndOfSentenceScanner scanner;

  private static final class SentenceDetectorState {
    private List<Double> sentProbs = new ArrayList<>();
  }

  private final OwnerOrPerThreadState<SentenceDetectorState> perThreadState =
      new OwnerOrPerThreadState<>(SentenceDetectorState::new,
          s -> s.sentProbs = new ArrayList<>());

  /**
   * The abbreviation dictionary index that backs {@link #isAcceptableBreak(CharSequence, int, int)}.
   * It is {@code null} if no abbreviation dictionary is available for the underlying model.
   */
  private final AbbreviationIndex abbIndex;

  protected final boolean useTokenEnd;

  /**
   * Initializes the sentence detector by downloading a default model.
   * @param language The language of the sentence detector.
   * @throws IOException Thrown if the model cannot be downloaded or saved.
   */
  public SentenceDetectorME(String language) throws IOException {
    this(DownloadUtil.downloadModel(language,
            ModelType.SENTENCE_DETECTOR, SentenceModel.class));
  }

  /**
   * Initializes the current instance.
   *
   * @param model the {@link SentenceModel}
   */
  public SentenceDetectorME(SentenceModel model) {
    this(model, model.getAbbreviations());
  }

  /**
   * Instantiates a {@link SentenceDetectorME} with an existing {@link SentenceModel}.
   *
   * @param model The {@link SentenceModel} to be used.
   * @param abbDict The {@link Dictionary} to be used. It must fit the language of the {@code model}.
   *     Its entries are read once, here; later changes to the {@code abbDict} instance do not
   *     affect this detector.
   */
  public SentenceDetectorME(SentenceModel model, Dictionary abbDict) {
    this.model = model.getMaxentModel();
    this.abbIndex = AbbreviationIndex.of(abbDict);
    SentenceDetectorFactory sdFactory = model.getFactory();
    cgen = sdFactory.getSDContextGenerator();
    scanner = sdFactory.getEndOfSentenceScanner();
    useTokenEnd = sdFactory.isUseTokenEnd();
  }

  /**
   * @deprecated Use a {@link SentenceDetectorFactory} to extend SentenceDetector functionality.
   */
  @Deprecated
  public SentenceDetectorME(SentenceModel model, Factory factory) {
    this.model = model.getMaxentModel();
    // if the model has custom EOS characters set, use this to get the context
    // generator and the EOS scanner; otherwise use language-specific defaults
    char[] customEOSCharacters = model.getEosCharacters();
    if (customEOSCharacters == null) {
      cgen = factory.createSentenceContextGenerator(model.getLanguage(),
          getAbbreviations(model.getAbbreviations()));
      scanner = factory.createEndOfSentenceScanner(model.getLanguage());
    } else {
      cgen = factory.createSentenceContextGenerator(
          getAbbreviations(model.getAbbreviations()), customEOSCharacters);
      scanner = factory.createEndOfSentenceScanner(customEOSCharacters);
    }
    abbIndex = AbbreviationIndex.of(model.getAbbreviations());
    useTokenEnd = model.useTokenEnd();
  }

  private static Set<String> getAbbreviations(Dictionary abbreviations) {
    if (abbreviations == null) {
      return Collections.emptySet();
    }
    return abbreviations.asStringSet();
  }

  /**
   * Detects sentences in given input {@link CharSequence}..
   *
   * @param s  The {@link CharSequence}. to be processed.
   *
   * @return   A string array containing individual sentences as elements.
   */
  @Override
  public String[] sentDetect(CharSequence s) {
    Span[] spans = sentPosDetect(s);
    String[] sentences;
    if (spans.length != 0) {
      sentences = new String[spans.length];
      for (int si = 0; si < spans.length; si++) {
        sentences[si] = spans[si].getCoveredText(s).toString();
      }
    }
    else {
      sentences = new String[] {};
    }
    return sentences;
  }

  // The Unicode White_Space set. It drives both the detection loop of sentPosDetect and the
  // position-to-span mapping, so both stages agree on what separates sentences.
  private static final CharClass WHITESPACE = CharClass.whitespace();

  private int getFirstWS(CharSequence s, int pos) {
    while (pos < s.length()) {
      final int cp = Character.codePointAt(s, pos);
      if (WHITESPACE.contains(cp)) {
        break;
      }
      pos += Character.charCount(cp);
    }
    return pos;
  }

  private int getFirstNonWS(CharSequence s, int pos) {
    while (pos < s.length()) {
      final int cp = Character.codePointAt(s, pos);
      if (!WHITESPACE.contains(cp)) {
        break;
      }
      pos += Character.charCount(cp);
    }
    return pos;
  }

  /**
   * Determines where the sentence after an accepted boundary starts. With {@code useTokenEnd}
   * the boundary moves to the end of the token that holds the delimiter, so that trailing
   * quotes and brackets stay with their sentence. A Han, Hiragana or Katakana word that
   * directly follows the delimiter, possibly after closing punctuation, starts the next
   * sentence there; Japanese and Chinese do not separate sentences by whitespace, so the end
   * of the whitespace delimited token would swallow the following sentences.
   */
  private int getSentenceStart(CharSequence s, int delimiterIndex) {
    final int afterDelimiter = delimiterIndex + 1;
    if (useTokenEnd) {
      final int afterClosing = skipPunctuation(s, afterDelimiter, false);
      if (startsUnspacedScriptWord(s, afterClosing)) {
        return afterClosing;
      }
      return getFirstNonWS(s, getFirstWS(s, afterDelimiter));
    }
    return getFirstNonWS(s, afterDelimiter);
  }

  /**
   * @return {@code true} if the text at {@code pos}, after any quotes or brackets, starts with
   *     a Han, Hiragana or Katakana character. Other scripts without letter case, such as
   *     Arabic, Hebrew, Devanagari or Thai, separate words by whitespace and do not qualify.
   */
  private static boolean startsUnspacedScriptWord(CharSequence s, int pos) {
    final int start = skipPunctuation(s, pos, true);
    if (start >= s.length()) {
      return false;
    }
    return switch (Character.UnicodeScript.of(Character.codePointAt(s, start))) {
      case HAN, HIRAGANA, KATAKANA -> true;
      default -> false;
    };
  }

  /**
   * Skips the closing quotes and brackets at {@code pos}, and the opening ones too if
   * {@code includeOpening} is {@code true}.
   *
   * @return The index of the first character that is not skipped.
   */
  private static int skipPunctuation(CharSequence s, int pos, boolean includeOpening) {
    while (pos < s.length()) {
      final int cp = Character.codePointAt(s, pos);
      final int type = Character.getType(cp);
      final boolean skip = type == Character.END_PUNCTUATION
          || type == Character.FINAL_QUOTE_PUNCTUATION
          || includeOpening && (type == Character.START_PUNCTUATION
              || type == Character.INITIAL_QUOTE_PUNCTUATION);
      if (!skip) {
        break;
      }
      pos += Character.charCount(cp);
    }
    return pos;
  }

  /**
   * Detects the position of the first words of sentences in a {@link CharSequence}.
   *
   * @param s The {@link CharSequence} to be processed.
   * @return An {@link Span span array} containing the positions of the end index of every sentence.
   */
  @Override
  public Span[] sentPosDetect(CharSequence s) {
    SentenceDetectorState state = perThreadState.get();
    List<Double> localProbs = new ArrayList<>();
    List<Integer> enders = scanner.getPositions(s);
    List<Integer> positions = new ArrayList<>(enders.size());

    for (int i = 0, end = enders.size(), index = 0; i < end; i++) {
      int cint = enders.get(i);
      // skip over the leading parts of non-token final delimiters
      int fws = getFirstWS(s,cint + 1);
      if (i + 1 < end && enders.get(i + 1) < fws) {
        // Do not skip if the character right after the delimiter is uppercase, or starts a
        // Han, Hiragana or Katakana word, as this likely indicates the start of a new
        // sentence (e.g., "Gedanken.Bek.") rather than a multi-period abbreviation
        // (e.g., "z.B.").
        int nextCharIdx = cint + 1;
        if ((nextCharIdx >= s.length() || !Character.isUpperCase(s.charAt(nextCharIdx)))
            && !startsUnspacedScriptWord(s, nextCharIdx)) {
          continue;
        }
      }
      if (positions.size() > 0 && cint < positions.get(positions.size() - 1)) continue;

      double[] probs = model.eval(cgen.getContext(s, cint));
      String bestOutcome = model.getBestOutcome(probs);

      if (bestOutcome.equals(SPLIT) && isAcceptableBreak(s, index, cint)) {
        if (index != cint) {
          positions.add(getSentenceStart(s, cint));
          localProbs.add(probs[model.getIndex(bestOutcome)]);
        }

        index = cint + 1;
      }
    }

    int[] starts = ArrayMath.toIntArray(positions);
    Span[] spans = mapPositionsToSpans(s, starts, localProbs);

    // Publish for backward-compatible probs() access (last-writer-wins under concurrency)
    state.sentProbs = localProbs;

    return spans;
  }

  /**
   * Maps accepted sentence-start positions to trimmed sentence {@link Span}s, the core of the
   * end-of-sentence position to span mapping (OPENNLP-205).
   *
   * <p>Each span runs from the previous position (or the text start) to the next position, with
   * Unicode {@code White_Space} trimmed from both edges. A candidate that is whitespace-only is
   * dropped together with its probability, so {@code probs} and the returned spans always stay
   * aligned; text after the last position becomes a final span with probability {@code 1.0}.
   * With no positions at all, the whole text is one trimmed span with probability {@code 1.0},
   * or no span when it is blank.</p>
   *
   * @param s      The text the positions refer to.
   * @param starts The accepted sentence-start positions, ascending.
   * @param probs  The probability per position; mutated (in every branch) so it exactly mirrors
   *               the probabilities of the returned spans.
   * @return The trimmed spans, in order, each carrying its probability via
   *         {@link Span#getProb()}.
   */
  Span[] mapPositionsToSpans(CharSequence s, int[] starts, List<Double> probs) {
    final List<Span> spans = new ArrayList<>(starts.length + 1);
    int sentStart = 0;
    for (int si = 0; si < starts.length; si++) {
      // A candidate might contain only whitespace; it is dropped together with its probability,
      // which keeps the spans and the probabilities aligned by construction.
      addTrimmedSpan(spans, s, sentStart, starts[si], probs.get(si));
      sentStart = starts[si];
    }
    // The text after the last position; with no positions at all this is the whole text, which
    // covers input without any accepted sentence end.
    if (starts.length == 0 || starts[starts.length - 1] != s.length()) {
      addTrimmedSpan(spans, s, sentStart, s.length(), 1d);
    }
    probs.clear();
    for (Span span : spans) {
      probs.add(span.getProb());
    }
    return spans.toArray(new Span[0]);
  }

  // Appends [start, end) as a span with the given probability attached, unless it is
  // whitespace-only and trims to nothing.
  private void addTrimmedSpan(List<Span> spans, CharSequence s, int start, int end,
      double prob) {
    Span span = trimmedSpan(s, start, end);
    if (span != null) {
      spans.add(new Span(span, prob));
    }
  }

  // Returns [start, end) with Unicode White_Space trimmed from both edges, or null when nothing
  // remains. Scans by code point, matching the CharClass discipline; all current White_Space
  // members are BMP, but this keeps surrogate pairs at the edges intact by construction.
  private Span trimmedSpan(CharSequence s, int start, int end) {
    while (start < end) {
      final int cp = Character.codePointAt(s, start);
      if (!WHITESPACE.contains(cp)) {
        break;
      }
      start += Character.charCount(cp);
    }
    while (end > start) {
      final int cp = Character.codePointBefore(s, end);
      if (!WHITESPACE.contains(cp)) {
        break;
      }
      end -= Character.charCount(cp);
    }
    return end > start ? new Span(start, end) : null;
  }

  /**
   * {@inheritDoc}
   *
   * The sequence was determined based on the previous call to {@link #sentDetect(CharSequence)}.
   *
   * @return an array with the same number of probabilities as for the last
   *     {@link #sentDetect(CharSequence)} call; if not applicable, an empty array
   */
  @Override
  public double[] probs() {
    return ArrayMath.toDoubleArray(perThreadState.get().sentProbs);
  }

  /**
   * Removes thread-local state to prevent classloader leaks in container environments.
   * Call when the thread is returned to a pool or the sentence detector is no longer needed.
   */
  public void clearThreadLocalState() {
    perThreadState.clearForCurrentThread();
  }

  /**
   * @return The probability for each sentence returned for the most recent call to
   *     {@link #sentDetect(CharSequence)}; if not applicable, an empty array
   * @deprecated Use {@link #probs()} instead.
   */
  @Deprecated(forRemoval = true, since = "2.5.5")
  public double[] getSentenceProbabilities() {
    return probs();
  }

  /**
   * Allows subclasses to check an overzealous (read: poorly
   * trained) model from flagging obvious non-breaks as breaks based
   * on some boolean determination of a break's acceptability.
   *
   * <p>Note: The implementation always returns {@code true} if no
   * abbreviation dictionary is available for the underlying model.</p>
   *
   * <p>Only a bounded region of {@code s} is consulted. An abbreviation occurrence starting at
   * {@code p} with length {@code L} can veto the break only when it starts at or before the
   * candidate and reaches it, that is when
   * {@code candidateIndex - L <= p <= candidateIndex}. Positions outside that window are
   * irrelevant by construction, so the decision costs time proportional to the longest
   * dictionary entry rather than to the length of {@code s}.</p>
   *
   * <p>A {@code candidateIndex} greater than {@code s.length()} cannot carry an abbreviation, so
   * the break is accepted rather than raising an {@link IndexOutOfBoundsException}. A
   * {@code candidateIndex} equal to {@code s.length()} is evaluated like any other index.</p>
   *
   * @param s the {@link CharSequence} in which the break occurred.
   * @param fromIndex the start of the segment currently being evaluated.
   * @param candidateIndex the index of the candidate sentence ending. A value below
   *     {@code fromIndex}, negative or greater than {@code s.length()} is accepted as a
   *     break.
   * @return {@code true} if the break is acceptable, {@code false} otherwise.
   */
  protected boolean isAcceptableBreak(CharSequence s, int fromIndex, int candidateIndex) {
    return abbIndex == null || abbIndex.allowsBreak(s, fromIndex, candidateIndex);
  }

  /**
   * An immutable, length-bucketed index over an abbreviation {@link Dictionary}. It answers
   * {@link #isAcceptableBreak(CharSequence, int, int)} by enumerating the few text positions
   * that can carry a relevant abbreviation and asking a hash set what is there, instead of
   * searching the whole text once per dictionary entry.
   */
  private static final class AbbreviationIndex {

    /**
     * The dictionary entries, folded to lower case unless the dictionary is case-sensitive.
     * Only the first token of a multi-token entry participates.
     */
    private final Set<String> entries;

    /**
     * The distinct entry lengths, ascending. These are the only window sizes worth probing.
     */
    private final int[] entryLengths;

    /**
     * The longest entry length, that is how far past a candidate a relevant match can reach.
     */
    private final int maxEntryLength;

    /**
     * Whether the dictionary matches case-sensitively.
     */
    private final boolean caseSensitive;

    /**
     * Creates an {@link AbbreviationIndex} over a {@link Dictionary}.
     *
     * @param abbDict The {@link Dictionary} to index, may be {@code null}.
     * @return An index over {@code abbDict}, or {@code null} if {@code abbDict} is {@code null}.
     */
    static AbbreviationIndex of(Dictionary abbDict) {
      return abbDict == null ? null : new AbbreviationIndex(abbDict);
    }

    /**
     * Reads {@code abbDict} once, so this instance is immutable and safe to share.
     *
     * @param abbDict The {@link Dictionary} to index. Must not be {@code null}.
     */
    private AbbreviationIndex(Dictionary abbDict) {
      caseSensitive = abbDict.isCaseSensitive();
      final Set<String> tokens = new HashSet<>();
      final SortedSet<Integer> lengths = new TreeSet<>();
      for (StringList abb : abbDict) {
        final String token = caseSensitive ? abb.getToken(0)
            : StringUtil.toLowerCase(abb.getToken(0));
        tokens.add(token);
        lengths.add(token.length());
      }
      entries = tokens;
      entryLengths = lengths.stream().mapToInt(Integer::intValue).toArray();
      maxEntryLength = entryLengths.length == 0 ? 0 : entryLengths[entryLengths.length - 1];
    }

    /**
     * Checks whether a sentence break at a candidate position is allowed by the {@link Dictionary}.
     *
     * @param s The text in which the break occurred.
     * @param fromIndex The start of the segment currently being evaluated.
     * @param candidateIndex The index of the candidate sentence ending.
     * @return {@code true} if a break at {@code candidateIndex} is allowed.
     */
    boolean allowsBreak(CharSequence s, int fromIndex, int candidateIndex) {
      final int textLength = s.length();
      if (entryLengths.length == 0 || candidateIndex < fromIndex || candidateIndex < 0
          || candidateIndex > textLength) {
        return true;
      }
      // Occurrences before the segment start do not participate.
      final int scanStart = StrictMath.max(0, fromIndex);
      // The window holds every position a relevant occurrence can start at, plus the longest
      // entry so that the text of an occurrence starting at the candidate is covered too.
      final int windowStart = codePointStart(s,
          StrictMath.max(scanStart, candidateIndex - maxEntryLength));
      final int windowEnd = codePointEnd(s,
          StrictMath.min(textLength, candidateIndex + maxEntryLength));
      // Case folding is applied to the window only. It is per code point, so it preserves
      // indices and yields exactly the characters a folding of the whole text would.
      final String window = caseSensitive
          ? s.subSequence(windowStart, windowEnd).toString()
          : toLowerCase(s, windowStart, windowEnd);

      for (final int tokenLength : entryLengths) {
        for (int pos = StrictMath.max(scanStart, candidateIndex - tokenLength);
             pos <= candidateIndex; pos++) {
          final int endPos = pos + tokenLength;
          if (endPos > textLength) {
            break; // the entry no longer fits, and it fits even less further right
          }
          if (!entries.contains(window.substring(pos - windowStart, endPos - windowStart))) {
            continue;
          }
          if (pos == fromIndex && endPos == candidateIndex + 1) {
            return false; // full abbreviation match at segment start -> no acceptable break
          }
          final char prevChar = s.charAt(pos == fromIndex ? pos : pos - 1);
          /*
           * Note:
           * Skip abbreviation candidate if regular characters exist directly before it,
           * That is, any letter or digit except: a whitespace, an apostrophe, or an opening round bracket.
           * This prevents mismatches from overlaps close to an actual sentence end.
           */
          if (Character.isWhitespace(prevChar) || isApostrophe(prevChar) || prevChar == '(') {
            return false; // in case of a valid abbreviation: the (sentence) break is not accepted
          }
        }
      }
      return true; // no abbreviation(s) at given positions: valid sentence boundary
    }

    /**
     * Lower-cases {@code [from, to)} exactly as {@link StringUtil#toLowerCase(CharSequence)}
     * lower-cases a whole text: per code point via {@link Character#toLowerCase(int)}.
     *
     * <p>Folding only the window is correct only because that mapping is 1:1 in {@code char}
     * count, so {@code pos - windowStart} taken from the unfolded text still indexes the folded
     * window. {@link String#toLowerCase()} must not be used here: full case mapping can expand
     * a code point (for example {@code İ} / U+0130) and would corrupt every offset in the window.</p>
     *
     * @param s The text to read from.
     * @param from The first index to fold, at a code point boundary.
     * @param to The index to stop at, at a code point boundary.
     * @return The folded characters of {@code [from, to)}.
     */
    private static String toLowerCase(CharSequence s, int from, int to) {
      final StringBuilder folded = new StringBuilder(to - from);
      int i = from;
      while (i < to) {
        final int cp = Character.codePointAt(s, i);
        folded.appendCodePoint(Character.toLowerCase(cp));
        i += Character.charCount(cp);
      }
      return folded.toString();
    }

    /**
     * @param s The text {@code index} refers to.
     * @param index The index to align.
     * @return {@code index}, moved one character left if it points at the trailing half of a
     *     surrogate pair, which is the only index a code point walk cannot start at.
     */
    private static int codePointStart(CharSequence s, int index) {
      if (index > 0 && index < s.length() && Character.isLowSurrogate(s.charAt(index))
          && Character.isHighSurrogate(s.charAt(index - 1))) {
        return index - 1;
      }
      return index;
    }

    /**
     * @param s The text {@code index} refers to.
     * @param index The index to align.
     * @return {@code index}, moved one character right if it splits a surrogate pair, which is
     *     the only index a code point walk cannot stop at.
     */
    private static int codePointEnd(CharSequence s, int index) {
      if (index > 0 && index < s.length() && Character.isHighSurrogate(s.charAt(index - 1))
          && Character.isLowSurrogate(s.charAt(index))) {
        return index + 1;
      }
      return index;
    }
  }

  /**
   * @param c The character to check.
   * @return {@code true} if the character represents an apostrophe, {@code false} otherwise.
   */
  private static boolean isApostrophe(char c) {
    return c == '\'' || c == '`' || c == '´';
  }

  /**
   * Starts a training of a {@link SentenceModel} with the given parameters.
   *
   * @param languageCode The ISO language code to train the model. Must not be {@code null}.
   * @param samples The {@link ObjectStream} of {@link SentenceSample} used as input for training.
   * @param sdFactory The {@link SentenceDetectorFactory} for creating related objects as defined via
   *     {@code mlParams}.
   * @param mlParams The {@link TrainingParameters} for the context of the training process.
   *
   * @return A valid, trained {@link SentenceModel} instance.
   * @throws IOException Thrown if IO errors occurred.
   */
  public static SentenceModel train(String languageCode,
      ObjectStream<SentenceSample> samples, SentenceDetectorFactory sdFactory,
      TrainingParameters mlParams) throws IOException {

    Map<String, String> manifestInfoEntries = new HashMap<>();

    // TODO: Fix the EventStream to throw exceptions when training goes wrong
    ObjectStream<Event> eventStream = new SDEventStream(samples,
        sdFactory.getSDContextGenerator(), sdFactory.getEndOfSentenceScanner());

    EventTrainer<TrainingParameters> trainer = TrainerFactory.getEventTrainer(mlParams, manifestInfoEntries);
    MaxentModel sentModel = trainer.train(eventStream);

    return new SentenceModel(languageCode, sentModel, manifestInfoEntries, sdFactory);
  }

}
