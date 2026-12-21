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

import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.chunker.ChunkerModel;
import opennlp.tools.models.ModelType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that models served from the local download home are checked against their
 * SHA-512 checksum, and that doing so does not require network access. A model is stored in
 * the download home only after it has been verified, also when callers request it at the
 * same time.
 * <p>
 * Tests use local files or a loopback HTTP server and never contact the CDN.
 */
public class DownloadUtilCacheIntegrityTest {

  private static final String CONNECT_TIMEOUT_PROPERTY = "OPENNLP_DOWNLOAD_CONNECT_TIMEOUT_MS";
  private static final String READ_TIMEOUT_PROPERTY = "OPENNLP_DOWNLOAD_READ_TIMEOUT_MS";
  private static final String DOWNLOAD_HOME_PROPERTY = "OPENNLP_DOWNLOAD_HOME";

  private static final String MODEL_FILENAME = "opennlp-test-chunker.bin";

  private static final int CONCURRENT_CALLERS = 8;
  private static final int CONCURRENT_ROUNDS = 50;
  private static final long CALLER_TIMEOUT_SECONDS = 30;

  /**
   * The model that gets published, downloaded, and whose checksum is the authoritative one.
   */
  private static final String PUBLISHED_MODEL = "/opennlp/tools/chunker/chunker170default.bin";

  /**
   * A different, but equally loadable, model. Used to replace a cached file so that the only
   * thing distinguishing it from the expected model is its checksum - not its parsability.
   */
  private static final String SUBSTITUTE_MODEL = "/opennlp/tools/chunker/chunker180custom.bin";

  @TempDir
  Path tempDir;

  private Path downloadHome;
  private Path remoteModel;
  private Path remoteChecksum;
  private URL modelUrl;
  private String previousDownloadHome;

  @BeforeEach
  void setUp() throws IOException {
    previousDownloadHome = System.getProperty(DOWNLOAD_HOME_PROPERTY);
    System.setProperty(DOWNLOAD_HOME_PROPERTY, tempDir.toString());
    downloadHome = tempDir.resolve(".opennlp");

    final Path remoteDir = Files.createDirectories(tempDir.resolve("remote"));
    remoteModel = remoteDir.resolve(MODEL_FILENAME);
    copyResource(PUBLISHED_MODEL, remoteModel);

    remoteChecksum = remoteDir.resolve(MODEL_FILENAME + ".sha512");
    Files.writeString(remoteChecksum, sha512(remoteModel) + "  " + MODEL_FILENAME,
        StandardCharsets.UTF_8);

    modelUrl = remoteModel.toUri().toURL();
  }

  @AfterEach
  void tearDown() {
    if (previousDownloadHome == null) {
      System.clearProperty(DOWNLOAD_HOME_PROPERTY);
    } else {
      System.setProperty(DOWNLOAD_HOME_PROPERTY, previousDownloadHome);
    }
  }

  /**
   * Sanity check: a first download validates and populates the cache, storing the published
   * checksum file next to the model so that later loads have something to check against.
   */
  @Test
  void testFirstDownloadPopulatesCache() throws IOException {
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class));
    assertTrue(Files.exists(downloadHome.resolve(MODEL_FILENAME)),
        "The model should have been cached in the download home");

    final Path sidecar = downloadHome.resolve(MODEL_FILENAME + ".sha512");
    assertTrue(Files.exists(sidecar), "The published checksum should have been stored");
    assertEquals(Files.readString(remoteChecksum, StandardCharsets.UTF_8).strip(),
        Files.readString(sidecar, StandardCharsets.UTF_8).strip(),
        "The stored checksum should be interchangeable with the published one");
  }

  /**
   * The actual defect: once a model is cached, its contents are never re-checked. The cached
   * file is replaced with a <em>different but perfectly loadable</em> model, so that a passing
   * result cannot be explained by the model parser rejecting garbage.
   */
  @Test
  void testTamperedCachedModelIsRejected() throws IOException {
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class));

    copyResource(SUBSTITUTE_MODEL, downloadHome.resolve(MODEL_FILENAME));

    final IllegalStateException e = assertThrows(IllegalStateException.class,
        () -> DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A cached model that no longer matches its published checksum must be rejected");
    assertTrue(e.getMessage().contains("SHA512"),
        "Expected a checksum failure, but got: " + e.getMessage());
  }

  /**
   * Guards the constraint called out in OPENNLP-1902: verifying the cache must not turn every
   * cached load into a network request. Both published artifacts are removed after the first
   * download, so any attempt to reach the "remote" side would fail.
   */
  @Test
  void testValidCachedModelLoadsWithoutNetworkAccess() throws IOException {
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class));

    Files.delete(remoteChecksum);
    Files.delete(remoteModel);

    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A valid cached model must still load when the CDN is unreachable");
  }

  /**
   * A blank checksum sidecar verifies no hash, so the cached model is rejected.
   */
  @Test
  void testBlankSidecarRejectsCachedModel() throws IOException {
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class));
    Files.writeString(downloadHome.resolve(MODEL_FILENAME + ".sha512"), " \n",
        StandardCharsets.UTF_8);

    final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
        () -> DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A cached model with a blank checksum file must be rejected");
    assertTrue(e.getMessage().contains("blank"),
        "Expected a blank checksum failure, but got: " + e.getMessage());
  }

  /**
   * A cache populated by an older OpenNLP release has no checksum sidecar. When the published
   * checksum is still reachable it must be used, so that pre-existing caches are covered too.
   */
  @Test
  void testLegacyCacheWithoutSidecarIsVerified() throws IOException {
    Files.createDirectories(downloadHome);
    copyResource(SUBSTITUTE_MODEL, downloadHome.resolve(MODEL_FILENAME));

    final IllegalStateException e = assertThrows(IllegalStateException.class,
        () -> DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A legacy cached model must be verified against the published checksum");
    assertTrue(e.getMessage().contains("SHA512"),
        "Expected a checksum failure, but got: " + e.getMessage());
  }

  /**
   * The other half of the legacy-cache decision: when there is no sidecar and the published
   * checksum cannot be reached either, the model is loaded rather than refused, so that an
   * offline download home populated by an older release keeps working. Nothing is stored in
   * that case, so the verification is retried the next time the CDN is available.
   */
  @Test
  void testLegacyCacheIsLoadedWhenChecksumIsUnreachable() throws IOException {
    Files.createDirectories(downloadHome);
    copyResource(PUBLISHED_MODEL, downloadHome.resolve(MODEL_FILENAME));
    Files.delete(remoteChecksum);

    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A legacy cached model must still load when the published checksum is unreachable");
    assertFalse(Files.exists(downloadHome.resolve(MODEL_FILENAME + ".sha512")),
        "Nothing should be stored when the published checksum could not be retrieved");
  }

  @Test
  @Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void testModelReadTimeoutLeavesCacheEmptyAndAllowsRetry() throws Exception {
    assertDownloadTimeoutAndRetry(false);
  }

  @Test
  @Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void testChecksumReadTimeoutLeavesCacheEmptyAndAllowsRetry() throws Exception {
    assertDownloadTimeoutAndRetry(true);
  }

  @Test
  @Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void testIndexReadTimeoutUsesLocalCopy() throws Exception {
    final String modelName = "opennlp-en-ud-ewt-sentence-1.3-2.5.4.bin";
    final Path localIndex = tempDir.resolve("index.html");
    final String cachedPage = "<a href='" + modelName + "'>Cached model</a>";
    Files.writeString(localIndex, cachedPage, StandardCharsets.UTF_8);

    final String previousTimeout = System.getProperty(READ_TIMEOUT_PROPERTY);
    final CountDownLatch releaseBody = new CountDownLatch(1);
    // Resources close in reverse order, so the stalled handler is released before the
    // server closes.
    try (ResourceInstallerHttpTest.StubServer server =
        new ResourceInstallerHttpTest.StubServer();
        AutoCloseable release = releaseBody::countDown) {
      final String remoteName = "opennlp-de-ud-gsd-sentence-1.3-2.5.4.bin";
      final byte[] remotePage = ("<a href='" + remoteName + "'>Remote model</a>\nx")
          .getBytes(StandardCharsets.UTF_8);
      server.route("/models/", out -> {
        ResourceInstallerHttpTest.StubServer.head(out, "200 OK",
            "Content-Length: " + remotePage.length, "");
        out.write(remotePage, 0, remotePage.length - 1);
        out.flush();
        try {
          releaseBody.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        out.write(remotePage[remotePage.length - 1]);
      });

      System.setProperty(READ_TIMEOUT_PROPERTY, "1500");
      final URL indexUrl = server.uri("/models/").toURL();
      final var models = new DownloadUtil.DownloadParser(indexUrl, localIndex).getAvailableModels();

      assertEquals(1, models.size());
      assertTrue(models.containsKey("en"), "Expected the cached index, not the incomplete remote index");
      assertEquals(server.uri("/models/" + modelName).toString(),
          models.get("en").get(ModelType.SENTENCE_DETECTOR).toExternalForm());
      assertEquals(cachedPage, Files.readString(localIndex, StandardCharsets.UTF_8));
    } finally {
      restoreProperty(READ_TIMEOUT_PROPERTY, previousTimeout);
    }
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"  ", "not-a-number", "1.5", "0", "-1", "2147483648"})
  void testInvalidTimeoutPropertiesUseDefaults(String value) throws Exception {
    final String previousConnect = System.getProperty(CONNECT_TIMEOUT_PROPERTY);
    final String previousRead = System.getProperty(READ_TIMEOUT_PROPERTY);
    final AtomicBoolean opened = new AtomicBoolean();
    try {
      restoreProperty(CONNECT_TIMEOUT_PROPERTY, value);
      restoreProperty(READ_TIMEOUT_PROPERTY, value);
      final URL indexUrl = URL.of(URI.create("http://localhost/models/"), new URLStreamHandler() {
        @Override
        protected URLConnection openConnection(URL url) {
          return new URLConnection(url) {
            @Override
            public void connect() {
              connected = true;
            }

            @Override
            public InputStream getInputStream() {
              opened.set(true);
              assertEquals(30_000, getConnectTimeout());
              assertEquals(60_000, getReadTimeout());
              return InputStream.nullInputStream();
            }
          };
        }
      });
      assertTrue(new DownloadUtil.DownloadParser(indexUrl, null).getAvailableModels().isEmpty());
      assertTrue(opened.get(), "The index must have been opened with the default timeouts");
    } finally {
      restoreProperty(CONNECT_TIMEOUT_PROPERTY, previousConnect);
      restoreProperty(READ_TIMEOUT_PROPERTY, previousRead);
    }
  }

  private static void restoreProperty(String name, String value) {
    if (value == null) {
      System.clearProperty(name);
    } else {
      System.setProperty(name, value);
    }
  }

  private void assertDownloadTimeoutAndRetry(boolean stallChecksum) throws Exception {
    final String previousTimeout = System.getProperty(READ_TIMEOUT_PROPERTY);
    final byte[] model = Files.readAllBytes(remoteModel);
    final byte[] checksum = Files.readAllBytes(remoteChecksum);
    final String modelPath = "/" + MODEL_FILENAME;
    final String checksumPath = modelPath + ".sha512";
    final String stalledPath = stallChecksum ? checksumPath : modelPath;
    final byte[] stalledBody = stallChecksum ? checksum : model;
    final CountDownLatch releaseBody = new CountDownLatch(1);
    final AtomicBoolean stallFirst = new AtomicBoolean(true);
    try (ResourceInstallerHttpTest.StubServer server =
        new ResourceInstallerHttpTest.StubServer()) {
      server.route(modelPath, out -> ResourceInstallerHttpTest.StubServer.ok(out, model));
      server.route(checksumPath, out -> ResourceInstallerHttpTest.StubServer.ok(out, checksum));
      server.route(stalledPath, out -> {
        if (!stallFirst.getAndSet(false)) {
          ResourceInstallerHttpTest.StubServer.ok(out, stalledBody);
          return;
        }
        ResourceInstallerHttpTest.StubServer.head(out, "200 OK",
            "Content-Length: " + stalledBody.length, "");
        out.write(stalledBody[0]);
        out.flush();
        try {
          // The baseline receives a complete response eventually, so the test fails
          // on the missing exception rather than waiting for the overall test limit.
          releaseBody.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        out.write(stalledBody, 1, stalledBody.length - 1);
      });

      System.setProperty(READ_TIMEOUT_PROPERTY, " 1500 ");
      final URL httpModel = server.uri(modelPath).toURL();
      final SocketTimeoutException failure = assertThrows(SocketTimeoutException.class,
          () -> DownloadUtil.downloadModel(httpModel, ChunkerModel.class));
      assertInstanceOf(SocketTimeoutException.class, failure.getCause());
      assertTrue(failure.getMessage().contains(server.uri(stalledPath).toString()),
          failure.getMessage());
      try (Stream<Path> files = Files.list(downloadHome)) {
        assertEquals(List.of(), files.toList(), "A timed-out download must leave no cached file");
      }

      releaseBody.countDown();
      assertNotNull(DownloadUtil.downloadModel(httpModel, ChunkerModel.class));
      assertEquals(sha512(remoteModel), sha512(downloadHome.resolve(MODEL_FILENAME)));
    } finally {
      releaseBody.countDown();
      restoreProperty(READ_TIMEOUT_PROPERTY, previousTimeout);
    }
  }

  /**
   * Callers that ask for the same model at the same time all get it. None of them may see the
   * model under its name before it is complete and verified.
   */
  @RepeatedTest(CONCURRENT_ROUNDS)
  void testConcurrentCallersAllGetTheModel() throws Exception {
    final CountDownLatch ready = new CountDownLatch(CONCURRENT_CALLERS);
    final CountDownLatch start = new CountDownLatch(1);
    final List<Future<ChunkerModel>> results = new ArrayList<>();
    final ExecutorService callers = Executors.newFixedThreadPool(CONCURRENT_CALLERS);
    try {
      for (int i = 0; i < CONCURRENT_CALLERS; i++) {
        results.add(callers.submit(() -> {
          ready.countDown();
          start.await();
          return DownloadUtil.downloadModel(modelUrl, ChunkerModel.class);
        }));
      }
      assertTrue(ready.await(CALLER_TIMEOUT_SECONDS, TimeUnit.SECONDS), "The callers did not start");
      start.countDown();
      for (Future<ChunkerModel> result : results) {
        assertNotNull(result.get(CALLER_TIMEOUT_SECONDS, TimeUnit.SECONDS));
      }
    } finally {
      callers.shutdownNow();
    }
    assertEquals(sha512(remoteModel), sha512(downloadHome.resolve(MODEL_FILENAME)),
        "The cached model should be the published one");
    try (Stream<Path> files = Files.list(downloadHome)) {
      assertEquals(List.of(MODEL_FILENAME, MODEL_FILENAME + ".sha512"),
          files.map(file -> file.getFileName().toString()).sorted().toList(),
          "Only the model and its checksum file should be left in the download home");
    }
  }

  /**
   * The checksum file stored next to a downloaded model gets the same permissions as the
   * model, so that every user who can read the model can also verify it.
   */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void testChecksumFileHasThePermissionsOfTheModel() throws IOException {
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class));

    assertEquals(Files.getPosixFilePermissions(downloadHome.resolve(MODEL_FILENAME)),
        Files.getPosixFilePermissions(downloadHome.resolve(MODEL_FILENAME + ".sha512")));
  }

  /**
   * A download that ends short fails its checksum and leaves no file in the download home, so
   * the next call downloads the model again instead of failing on the truncated copy.
   */
  @Test
  void testTruncatedDownloadLeavesNoFileBehind() throws IOException {
    final byte[] published = Files.readAllBytes(remoteModel);
    Files.write(remoteModel, Arrays.copyOf(published, published.length / 2));

    final IllegalStateException e = assertThrows(IllegalStateException.class,
        () -> DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "A truncated download must fail its checksum");
    assertTrue(e.getMessage().startsWith("SHA512 checksum validation failed for " + MODEL_FILENAME + "."),
        "Expected a checksum failure naming the model, but got: " + e.getMessage());
    try (Stream<Path> files = Files.list(downloadHome)) {
      assertEquals(List.of(), files.toList(), "A failed download must leave no file behind");
    }

    Files.write(remoteModel, published);
    assertNotNull(DownloadUtil.downloadModel(modelUrl, ChunkerModel.class),
        "The model must be downloaded again once the published model is complete");
  }

  private void copyResource(String resource, Path target) throws IOException {
    try (InputStream in = DownloadUtilCacheIntegrityTest.class.getResourceAsStream(resource)) {
      assertNotNull(in, "Missing test resource: " + resource);
      Files.createDirectories(target.getParent());
      Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private String sha512(Path file) throws IOException {
    try {
      final MessageDigest digest = MessageDigest.getInstance("SHA-512");
      return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file)));
    } catch (NoSuchAlgorithmException e) {
      throw new IOException("SHA-512 algorithm not found", e);
    }
  }
}
