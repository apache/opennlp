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

package opennlp.tools.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.commons.Internal;
import opennlp.tools.models.ModelType;
import opennlp.tools.util.model.BaseModel;

/**
 * This class facilitates the downloading of pretrained OpenNLP models.
 * <p>
 * The {@code OPENNLP_DOWNLOAD_CONNECT_TIMEOUT_MS} and
 * {@code OPENNLP_DOWNLOAD_READ_TIMEOUT_MS} system properties set the connection and
 * read timeouts for model, checksum, and index requests. Values must be positive
 * decimal integers in milliseconds; missing or invalid values use the defaults of 30
 * and 60 seconds. The read timeout limits idle time during a read, not the total
 * download time.
 */
public class DownloadUtil {

  private static final Logger logger = LoggerFactory.getLogger(DownloadUtil.class);

  private static final String BASE_URL =
      System.getProperty("OPENNLP_DOWNLOAD_BASE_URL", "https://dlcdn.apache.org/opennlp/");
  private static final String MODEL_URI_PATH =
      System.getProperty("OPENNLP_DOWNLOAD_MODEL_PATH", "models/ud-models-1.3/");
  private static final String OPENNLP_DOWNLOAD_HOME = "OPENNLP_DOWNLOAD_HOME";
  private static final String CONNECT_TIMEOUT_PROPERTY = "OPENNLP_DOWNLOAD_CONNECT_TIMEOUT_MS";
  private static final String READ_TIMEOUT_PROPERTY = "OPENNLP_DOWNLOAD_READ_TIMEOUT_MS";
  private static final int DEFAULT_CONNECT_TIMEOUT_MS = 30_000;
  private static final int DEFAULT_READ_TIMEOUT_MS = 60_000;
  private static final String CHECKSUM_EXTENSION = ".sha512";
  private static final String INDEX_EXTENSION = ".index.html";
  private static final String TEMP_EXTENSION = ".tmp";

  /**
   * One lock per model file, held while a caller checks whether the model is present and
   * downloads it, so that callers in this JVM wait for a download in progress.
   */
  private static final ConcurrentMap<Path, Lock> DOWNLOAD_LOCKS = new ConcurrentHashMap<>();

  private static Map<String, Map<ModelType, URL>> availableModels;

  /**
   * Checks if a model of the specified {@code modelType} has been downloaded already
   * for a particular {@code language}.
   *
   * @param language  The ISO language code of the requested model.
   * @param modelType The {@link ModelType type} of model.
   * @return {@code true} if a model exists locally, {@code false} otherwise.
   * @throws IOException Thrown if IO errors occurred.
   * @throws IllegalArgumentException Thrown if the checksum file of the local model is blank.
   * @throws IllegalStateException Thrown if the computed hash sum of the local model file
   *                               does not match the expected one.
   */
  static boolean existsModel(String language, ModelType modelType) throws IOException {
    Map<ModelType, URL> modelsByLanguage = getAvailableModels().get(language);
    if (modelsByLanguage == null) {
      return false;
    } else {
      final URL url = modelsByLanguage.get(modelType);
      if (url != null) {
        final Path homeDirectory = getDownloadHome();
        final String extUrl = url.toExternalForm();
        final String filename = extUrl.substring(extUrl.lastIndexOf("/") + 1);
        final Path localFile = homeDirectory.resolve(filename);
        boolean exists;
        if (Files.exists(localFile)) {
          // if this does not throw the requested model is valid!
          validateCachedModel(url + CHECKSUM_EXTENSION, localFile);
          exists = true;
        } else {
          exists = false;
        }
        return exists;
      } else {
        return false;
      }
    }
  }

  /**
   * Triggers a download for the specified {@link ModelType}.
   *
   * @param language  The ISO language code of the requested model.
   * @param modelType The {@link ModelType type} of model.
   * @param type      The class of the resulting model.
   * @param <T>       The generic type which is a subclass of {@link BaseModel}.
   * @return A model instance of type {@link T}.
   * @throws IOException Thrown if IO errors occurred or the model is invalid.
   * @throws IllegalArgumentException Thrown if the checksum file of the model is blank.
   * @throws IllegalStateException Thrown if the computed hash sum of the model file
   *                               does not match the expected one.
   */
  public static <T extends BaseModel> T downloadModel(String language, ModelType modelType,
                                                      Class<T> type) throws IOException {

    if (getAvailableModels().containsKey(language)) {
      final URL url = getAvailableModels().get(language).get(modelType);
      if (url != null) {
        return downloadModel(url, type);
      }
    }

    throw new IOException("There is no model available: " + language + " " + modelType.getName());
  }

  /**
   * Downloads a model from a {@link URL}.
   * <p>
   * The model is saved to an {@code .opennlp/} directory
   * located in the user's home directory. This directory will be created
   * if it does not already exist. If a model to be downloaded already
   * exists in that directory, the model will not be re-downloaded, but it is
   * verified against its SHA-512 checksum before it is loaded.
   * <p>
   * A downloaded model is stored under its name only after it has been verified, so a
   * download that fails leaves no file behind, and callers that request the same model at the
   * same time each load a verified copy.
   *
   * @param url  The model's {@link URL}.
   * @param type The class of the resulting model {@link T}.
   * @param <T>  The generic type which is a subclass of {@link BaseModel}.
   * @return A model instance of type {@link T}.
   * @throws IOException Thrown if the model cannot be downloaded.
   * @throws IllegalArgumentException Thrown if the checksum file of the model is blank.
   * @throws IllegalStateException Thrown if the computed hash sum of the model file
   *                               does not match the expected one.
   */
  public static <T extends BaseModel> T downloadModel(URL url, Class<T> type) throws IOException {

    final Path homeDirectory = getDownloadHome();

    if (!Files.isDirectory(homeDirectory)) {
      try {
        Files.createDirectories(homeDirectory);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }

    final String filename = url.toString().substring(url.toString().lastIndexOf("/") + 1);
    final Path localFile = homeDirectory.resolve(filename);

    final boolean download;
    final Lock lock = DOWNLOAD_LOCKS.computeIfAbsent(localFile.toAbsolutePath().normalize(),
        file -> new ReentrantLock());
    lock.lock();
    try {
      download = !Files.exists(localFile);
      if (download) {
        logger.debug("Downloading model to {}.", localFile);
        downloadVerified(url, localFile);
        logger.debug("Download complete.");
      }
    } finally {
      lock.unlock();
    }
    if (!download) {
      logger.debug("Model file '{}' already exists. Skipping download.", filename);
      validateCachedModel(url + CHECKSUM_EXTENSION, localFile);
    }

    try {
      return type.getConstructor(Path.class).newInstance(localFile);
    } catch (Exception e) {
      throw new IOException("Could not initialize Model of type " + type.getTypeName(), e);
    }
  }

  /**
   * Lists the models published in the model index. A copy of the last index read is kept in
   * the download directory and used when the index cannot be read. An empty result is not
   * kept, so the next call reads the index again.
   *
   * @return The model URLs per language and {@link ModelType}. Empty if neither the index nor
   *     its local copy lists models.
   */
  public static Map<String, Map<ModelType, URL>> getAvailableModels() {
    if (availableModels == null) {
      try {
        final DownloadParser p = new DownloadParser(new URI(BASE_URL + MODEL_URI_PATH).toURL(),
            getDownloadHome().resolve(indexFileName(MODEL_URI_PATH)));
        final Map<String, Map<ModelType, URL>> models = p.getAvailableModels();
        if (models.isEmpty()) {
          return Collections.emptyMap();
        }
        availableModels = models;
      } catch (MalformedURLException | URISyntaxException e) {
        throw new RuntimeException(e);
      }
    }
    return Collections.unmodifiableMap(availableModels);
  }

  /**
   * Downloads a model to a temporary file next to its final location and verifies it there.
   * Only a verified model is moved to its final location, after its checksum file has been
   * stored next to it, so that subsequent loads of the cached file can be verified without
   * contacting the CDN again. If a model appeared under that name meanwhile, for example from
   * another process, the move fails and that model is verified and used instead, since other
   * callers may already be reading it.
   *
   * @param url   The model's {@link URL}.
   * @param model The final location of the model.
   * @throws IOException Thrown if the model or its checksum could not be retrieved, or the
   *                     checksum could not be computed.
   * @throws IllegalArgumentException Thrown if the checksum file is blank.
   * @throws IllegalStateException Thrown if the checksum did not match.
   */
  private static void downloadVerified(URL url, Path model) throws IOException {
    final Path temporary = temporarySibling(model);
    try {
      try (InputStream in = openDownloadStream(url)) {
        Files.copy(in, temporary);
      } catch (SocketTimeoutException e) {
        throw downloadTimeout("model", url, e);
      }
      final String checksumFile = downloadChecksumFile(url + CHECKSUM_EXTENSION, model);
      final String expectedChecksum = parseChecksum(checksumFile);
      verifyChecksum(temporary, model, expectedChecksum);
      storeChecksumFile(model, checksumFile);
      try {
        Files.move(temporary, model);
      } catch (FileAlreadyExistsException e) {
        logger.debug("Model file '{}' was stored by another caller meanwhile.", model.getFileName());
        verifyChecksum(model, model, expectedChecksum);
      }
    } finally {
      deleteTemporary(temporary);
    }
  }

  /**
   * Validates a model that is already present in the download home.
   * <p>
   * The expected checksum stored by a previous download is used, so no network access is
   * required on this path. When no checksum was stored - the download home was populated by
   * an OpenNLP version that predates this check - the published checksum is fetched once and
   * then stored. If it cannot be retrieved, the model is loaded and a warning is logged,
   * which preserves the behaviour of those earlier versions for offline environments.
   *
   * @param sha512      the url to get the sha512 hash
   * @param cachedModel the cached model file to check
   * @throws IOException thrown if the checksum could not be retrieved or computed
   * @throws IllegalArgumentException thrown if the checksum file is blank
   * @throws IllegalStateException thrown if the checksum did not match
   */
  private static void validateCachedModel(String sha512, Path cachedModel) throws IOException {
    final Path checksumFile = checksumPathFor(cachedModel);

    if (Files.exists(checksumFile)) {
      verifyChecksum(cachedModel, cachedModel,
          parseChecksum(Files.readString(checksumFile, StandardCharsets.UTF_8)));
      return;
    }

    final String publishedChecksumFile;
    try {
      publishedChecksumFile = downloadChecksumFile(sha512, cachedModel);
    } catch (IOException e) {
      logger.warn("Could not retrieve the expected checksum for cached model '{}'. "
          + "Its integrity has not been verified.", cachedModel.getFileName(), e);
      return;
    }

    verifyChecksum(cachedModel, cachedModel, parseChecksum(publishedChecksumFile));
    storeChecksumFile(cachedModel, publishedChecksumFile);
  }

  /**
   * Retrieves the published {@code ".sha512"} file. Its content is returned unmodified so that
   * the copy stored next to the model stays interchangeable with the published one.
   */
  private static String downloadChecksumFile(String sha512, Path model) throws IOException {
    try {
      // Download SHA512 checksum file
      final URL hashSum = new URI(sha512).toURL();
      try (BufferedReader reader = new BufferedReader(
          new InputStreamReader(openDownloadStream(hashSum)))) {
        return reader.readLine();
      } catch (SocketTimeoutException e) {
        throw downloadTimeout("checksum", hashSum, e);
      }
    } catch (URISyntaxException use) {
      throw new IOException("Expected SHA512 checksum could not be retrieved for " +
          model.getFileName(), use);
    }
  }

  private static InputStream openDownloadStream(URL url) throws IOException {
    final URLConnection connection = url.openConnection();
    connection.setConnectTimeout(positiveTimeout(CONNECT_TIMEOUT_PROPERTY, DEFAULT_CONNECT_TIMEOUT_MS));
    connection.setReadTimeout(positiveTimeout(READ_TIMEOUT_PROPERTY, DEFAULT_READ_TIMEOUT_MS));
    return connection.getInputStream();
  }

  private static int positiveTimeout(String property, int fallback) {
    final String configured = System.getProperty(property);
    if (configured != null) {
      try {
        final int value = Integer.parseInt(configured.trim());
        if (value > 0) {
          return value;
        }
      } catch (NumberFormatException ignored) {
        // Use the default for invalid or out-of-range values.
      }
    }
    return fallback;
  }

  private static SocketTimeoutException downloadTimeout(String resource, URL url,
      SocketTimeoutException cause) {
    final SocketTimeoutException failure =
        new SocketTimeoutException("Timed out downloading " + resource + " from " + url);
    failure.initCause(cause);
    return failure;
  }

  /**
   * Extracts the hash from the content of a checksum file, which holds the hash followed by the
   * name of the file it applies to. The hash is the first run of characters that are not Unicode
   * {@code White_Space}, see {@link StringUtil#splitOnUnicodeWhitespace(CharSequence)}, so the
   * result does not depend on the whitespace mode.
   *
   * @param checksumFileContent The file content.
   * @return The hash, or {@code null} if the content is {@code null} or blank.
   */
  static String parseChecksum(String checksumFileContent) {
    if (checksumFileContent == null) {
      return null;
    }
    final String[] fields = StringUtil.splitOnUnicodeWhitespace(checksumFileContent);
    return fields.length == 0 ? null : fields[0];
  }

  /**
   * Compares the SHA-512 hash of a model file with the expected one.
   *
   * @param file The file that holds the model.
   * @param model The location of the model, which names it in error messages.
   * @param expectedChecksum The expected hash, or {@code null} if the checksum file is blank.
   * @throws IllegalArgumentException Thrown if the checksum file is blank.
   * @throws IOException Thrown if the hash cannot be computed.
   * @throws IllegalStateException Thrown if the hashes differ.
   */
  private static void verifyChecksum(Path file, Path model, String expectedChecksum)
      throws IOException {
    if (expectedChecksum == null) {
      throw new IllegalArgumentException("The checksum file for " + model.getFileName() + " is blank");
    }
    final String actualChecksum = Checksums.hexDigest(file, Checksums.SHA_512);
    if (!actualChecksum.equalsIgnoreCase(expectedChecksum)) {
      throw new IllegalStateException("SHA512 checksum validation failed for " + model.getFileName() +
          ". Expected: " + expectedChecksum + ", but got: " + actualChecksum);
    }
  }

  /**
   * Stores the published checksum file alongside the model, so that a reader never sees a
   * partly written checksum file. A failure to do so is not fatal: it only means the next load
   * falls back to retrieving the published checksum again. If a checksum file is already there,
   * for example because a reader has it open while another caller stores the same file, it is
   * kept and the failure is only logged at debug level.
   */
  private static void storeChecksumFile(Path model, String checksumFileContent) {
    final Path checksumFile = checksumPathFor(model);
    try {
      writeAtomically(checksumFile, checksumFileContent);
    } catch (IOException e) {
      if (Files.exists(checksumFile)) {
        logger.debug("Could not replace the expected checksum at {}.", checksumFile, e);
      } else {
        logger.warn("Could not store the expected checksum at {}.", checksumFile, e);
      }
    }
  }

  private static Path checksumPathFor(Path model) {
    return model.resolveSibling(model.getFileName() + CHECKSUM_EXTENSION);
  }

  /**
   * Writes a text file through a temporary file in the same directory that then replaces the
   * file, so a reader never sees a partly written file.
   *
   * @param target The file to write.
   * @param content The content, written as UTF-8.
   * @throws IOException Thrown if the file could not be written.
   */
  private static void writeAtomically(Path target, String content) throws IOException {
    final Path temporary = temporarySibling(target);
    try {
      Files.writeString(temporary, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
      try {
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      deleteTemporary(temporary);
    }
  }

  /**
   * Names a temporary file in the directory of a target file. The name is unique, and the file
   * is created with the default permissions like the target, unlike
   * {@link Files#createTempFile(Path, String, String, java.nio.file.attribute.FileAttribute[])},
   * which makes the file readable by its owner only on POSIX file systems.
   *
   * @param target The target file.
   * @return The path of the temporary file, which does not exist yet.
   */
  private static Path temporarySibling(Path target) {
    return target.toAbsolutePath()
        .resolveSibling(target.getFileName() + "." + UUID.randomUUID() + TEMP_EXTENSION);
  }

  /**
   * Deletes a temporary file if it is left over. A failure is only logged, so it does not hide
   * the exception of the operation that used the file.
   *
   * @param temporary The temporary file.
   */
  private static void deleteTemporary(Path temporary) {
    try {
      Files.deleteIfExists(temporary);
    } catch (IOException e) {
      logger.warn("Could not delete the temporary file {}.", temporary, e);
    }
  }

  /**
   * Names the local copy of the model index after the last segment of the model path, for
   * example {@code ud-models-1.3.index.html} for {@code models/ud-models-1.3/}. The base URL
   * is not part of the name, so hosts that serve the same model path share the copy.
   *
   * @param modelPath The model path, with or without trailing slashes.
   * @return The file name.
   */
  static String indexFileName(String modelPath) {
    String path = modelPath;
    while (path.endsWith("/")) {
      path = path.substring(0, path.length() - 1);
    }
    return path.substring(path.lastIndexOf('/') + 1) + INDEX_EXTENSION;
  }

  private static Path getDownloadHome() {
    return Paths.get(System.getProperty(OPENNLP_DOWNLOAD_HOME,
            System.getProperty("user.home"))).resolve(".opennlp");
  }

  @Internal
  static class DownloadParser {

    private static final String ANCHOR_START = "<a href=";
    private static final String ANCHOR_END = "</a>";
    private static final char TAG_END = '>';

    private final URL indexUrl;
    private final Path localIndex;

    /**
     * Initializes a parser that keeps a copy of the index page.
     *
     * @param indexUrl The index page.
     * @param localIndex The file that keeps a copy of the index page, or {@code null} to
     *     keep no copy.
     * @throws IllegalArgumentException Thrown if {@code indexUrl} is {@code null}.
     */
    DownloadParser(URL indexUrl, Path localIndex) {
      this.indexUrl = ParamChecks.requireNonNullArg(indexUrl, "indexUrl");
      this.localIndex = localIndex;
    }

    /**
     * Lists the models of the index page. If the page lists models, it is stored as the
     * local copy. Otherwise, for example if the page cannot be read, the local copy is used.
     *
     * @return The model URLs per language and {@link ModelType}. Empty if neither the page
     *     nor the local copy lists models.
     * @throws MalformedURLException Thrown if a model URL is malformed.
     * @throws URISyntaxException Thrown if a model URL is not a valid URI.
     */
    Map<String, Map<ModelType, URL>> getAvailableModels()
        throws MalformedURLException, URISyntaxException {
      final String page = fetchPageIndex();
      if (page != null) {
        final Map<String, Map<ModelType, URL>> models = toMap(extractLinks(page));
        if (!models.isEmpty()) {
          storeLocalIndex(page);
          return models;
        }
      }
      final String local = readLocalIndex();
      if (local == null) {
        return new HashMap<>();
      }
      logger.info("Using the local copy of the model index at {}.", localIndex);
      return toMap(extractLinks(local));
    }

    /**
     * Reads the local copy of the index page.
     *
     * @return The page content, or {@code null} if there is no readable copy.
     */
    private String readLocalIndex() {
      if (localIndex == null || !Files.isRegularFile(localIndex)) {
        return null;
      }
      try {
        return Files.readString(localIndex, StandardCharsets.UTF_8);
      } catch (IOException e) {
        logger.warn("Could not read the local copy of the model index at {}.", localIndex, e);
        return null;
      }
    }

    /**
     * Stores the index page as the local copy. The page is written to a temporary file that
     * then replaces the copy, so a reader never sees a partly written copy. A failure is only
     * logged.
     *
     * @param page The page content.
     */
    private void storeLocalIndex(String page) {
      if (localIndex == null) {
        return;
      }
      try {
        Files.createDirectories(localIndex.toAbsolutePath().getParent());
        writeAtomically(localIndex, page);
      } catch (IOException e) {
        logger.warn("Could not store the local copy of the model index at {}.", localIndex, e);
      }
    }

    /**
     * Collects the href values of the anchor elements in an index page. The tag name and
     * attribute are matched ignoring case, the value is quoted with double or single quotes,
     * a value ends at its closing quote followed by {@code >}, a link ends at the first
     * {@code </a>}, and both may span lines. An anchor whose value is not quoted, or whose
     * value or tag is not closed, is skipped.
     *
     * @param page The page content.
     * @return The href values in order.
     */
    List<String> extractLinks(String page) {
      final List<String> links = new ArrayList<>();
      int from = 0;
      while ((from = indexOfIgnoreCase(page, ANCHOR_START, from)) != -1) {
        final int quoteAt = from + ANCHOR_START.length();
        from = quoteAt;
        if (quoteAt >= page.length()) {
          break;
        }
        final char quote = page.charAt(quoteAt);
        if (quote != '"' && quote != '\'') {
          continue;
        }
        final int valueStart = quoteAt + 1;
        final int valueEnd = closingQuote(page, quote, valueStart);
        if (valueEnd == -1) {
          continue;
        }
        final int close = indexOfIgnoreCase(page, ANCHOR_END, valueEnd + 2);
        if (close == -1) {
          break;
        }
        links.add(page.substring(valueStart, valueEnd));
        from = close + ANCHOR_END.length();
      }
      return links;
    }

    /**
     * Finds the quote that closes an attribute value and is followed by the end of the tag.
     *
     * @param page The page content.
     * @param quote The quote character that opened the value.
     * @param from The first offset of the value.
     * @return The offset of the closing quote, or {@code -1}.
     */
    private int closingQuote(String page, char quote, int from) {
      for (int at = page.indexOf(quote, from); at != -1; at = page.indexOf(quote, at + 1)) {
        if (at + 1 < page.length() && page.charAt(at + 1) == TAG_END) {
          return at;
        }
      }
      return -1;
    }

    /**
     * Finds a literal in the text, ignoring case.
     *
     * @param text The text.
     * @param literal The literal.
     * @param from The start offset.
     * @return The first match offset, or {@code -1}.
     */
    private int indexOfIgnoreCase(String text, String literal, int from) {
      for (int i = from; i + literal.length() <= text.length(); i++) {
        if (text.regionMatches(true, i, literal, 0, literal.length())) {
          return i;
        }
      }
      return -1;
    }

    private Map<String, Map<ModelType, URL>> toMap(List<String> links)
        throws MalformedURLException, URISyntaxException {
      final Map<String, Map<ModelType, URL>> result = new HashMap<>();
      for (String link : links) {
        if (link.endsWith(".bin")) {
          if (link.contains("de-ud")) { // German
            addModel("de", link, result);
          } else if (link.contains("en-ud")) { // English
            addModel("en", link, result);
          } else if (link.contains("it-ud")) { // Italian
            addModel("it", link, result);
          } else if (link.contains("nl-ud")) { // Dutch
            addModel("nl", link, result);
          } else if (link.contains("fr-ud")) { // French
            addModel("fr", link, result);
          } else if (link.contains("af-ud")) { // Afrikaans
            addModel("af", link, result);
          } else if (link.contains("bg-ud")) { // Bulgarian
            addModel("bg", link, result);
          } else if (link.contains("ca-ud")) { // Catalan
            addModel("ca", link, result);
          } else if (link.contains("cs-ud")) { // Czech
            addModel("cs", link, result);
          } else if (link.contains("hr-ud")) { // Croatian
            addModel("hr", link, result);
          } else if (link.contains("da-ud")) { // Danish
            addModel("da", link, result);
          } else if (link.contains("el-ud")) { // Greek
            addModel("el", link, result);
          } else if (link.contains("es-ud")) { // Spanish
            addModel("es", link, result);
          } else if (link.contains("et-ud")) { // Estonian
            addModel("et", link, result);
          } else if (link.contains("eu-ud")) { // Basque
            addModel("eu", link, result);
          } else if (link.contains("fa-ud")) { // Persian
            addModel("fa", link, result);
          } else if (link.contains("fi-ud")) { // Finnish
            addModel("fi", link, result);
          } else if (link.contains("ga-ud")) { // Irish
            addModel("ga", link, result);
          } else if (link.contains("hy-ud")) { // Armenian
            addModel("hy", link, result);
          } else if (link.contains("id-ud")) { // Indonesian
            addModel("id", link, result);
          } else if (link.contains("is-ud")) { // Icelandic
            addModel("is", link, result);
          } else if (link.contains("ka-ud")) { // Georgian
            addModel("ka", link, result);
          } else if (link.contains("kk-ud")) { // Kazakh
            addModel("kk", link, result);
          } else if (link.contains("ko-ud")) { // Korean
            addModel("ko", link, result);
          } else if (link.contains("lv-ud")) { // Latvian
            addModel("lv", link, result);
          } else if (link.contains("no-ud")) { // Norwegian
            addModel("no", link, result);
          } else if (link.contains("pl-ud")) { // Polish
            addModel("pl", link, result);
          } else if (link.contains("pt-ud")) { // Portuguese
            addModel("pt", link, result);
          } else if (link.contains("ro-ud")) { // Romanian
            addModel("ro", link, result);
          } else if (link.contains("ru-ud")) { // Russian
            addModel("ru", link, result);
          } else if (link.contains("sr-ud")) { // Serbian
            addModel("sr", link, result);
          } else if (link.contains("sk-ud")) { // Slovak
            addModel("sk", link, result);
          } else if (link.contains("sl-ud")) { // Slovenian
            addModel("sl", link, result);
          } else if (link.contains("sv-ud")) { // Swedish
            addModel("sv", link, result);
          } else if (link.contains("tr-ud")) { // Turkish
            addModel("tr", link, result);
          } else if (link.contains("uk-ud")) { // Ukrainian
            addModel("uk", link, result);
          }
        }
      }
      return result;
    }

    private void addModel(String locale, String link, Map<String, Map<ModelType, URL>> result)
        throws URISyntaxException, MalformedURLException {
      final Map<ModelType, URL> models = result.getOrDefault(locale, new HashMap<>());
      final String combined = (indexUrl.toString().endsWith("/") ? indexUrl : indexUrl + "/") + link;
      final URL url = new URI(combined).toURL();
      if (link.contains("sentence")) {
        models.put(ModelType.SENTENCE_DETECTOR, url);
      } else if (link.contains("tokens")) {
        models.put(ModelType.TOKENIZER, url);
      } else if (link.contains("lemma")) {
        models.put(ModelType.LEMMATIZER, url);
      } else if (link.contains("pos")) {
        models.put(ModelType.POS, url);
      }

      result.putIfAbsent(locale, models);
    }

    /**
     * Reads the index page from its URL, joining its lines.
     *
     * @return The page content, or {@code null} if the page could not be read completely.
     */
    private String fetchPageIndex() {
      final StringBuilder html = new StringBuilder();
      try (BufferedReader br = new BufferedReader(
          new InputStreamReader(openDownloadStream(indexUrl), StandardCharsets.UTF_8))) {
        String line;
        while ((line = br.readLine()) != null) {
          html.append(line);
        }
      } catch (IOException e) {
        logger.warn("Could not read the model index from {}: {}", indexUrl, e.getMessage());
        return null;
      }

      return html.toString();
    }
  }
}
