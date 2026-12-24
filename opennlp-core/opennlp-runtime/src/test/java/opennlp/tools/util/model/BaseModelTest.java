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

package opennlp.tools.util.model;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidClassException;
import java.io.ObjectOutputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.chunker.ChunkSample;
import opennlp.tools.chunker.ChunkSampleStream;
import opennlp.tools.chunker.ChunkerFactory;
import opennlp.tools.chunker.ChunkerME;
import opennlp.tools.chunker.ChunkerModel;
import opennlp.tools.formats.ResourceAsStreamFactory;
import opennlp.tools.util.InvalidFormatException;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.PlainTextByLineStream;
import opennlp.tools.util.TrainingParameters;

/**
 * Tests model loading and deserialization in {@link BaseModel}.
 */
public class BaseModelTest {

  private static ChunkerModel model;

  @BeforeAll
  static void trainModel() throws IOException {
    ResourceAsStreamFactory in = new ResourceAsStreamFactory(BaseModelTest.class,
        "/opennlp/tools/chunker/test.txt");

    ObjectStream<ChunkSample> sampleStream = new ChunkSampleStream(
        new PlainTextByLineStream(in, StandardCharsets.UTF_8));

    TrainingParameters params = new TrainingParameters();
    params.put(Parameters.ITERATIONS_PARAM, 5);
    params.put(Parameters.CUTOFF_PARAM, 1);

    model = ChunkerME.train("eng", sampleStream, params, new ChunkerFactory());
  }

  @Test
  void testDeserializeRoundTrip() throws Exception {

    final ByteArrayOutputStream bytesOut = new ByteArrayOutputStream();
    try (ObjectOutputStream oos = new ObjectOutputStream(bytesOut)) {
      oos.writeObject(model);
    }

    final ChunkerModel deserialized = BaseModel.deserialize(
        ChunkerModel.class, new ByteArrayInputStream(bytesOut.toByteArray()));
    Assertions.assertNotNull(deserialized);
    Assertions.assertEquals(model.getLanguage(), deserialized.getLanguage());
  }

  @Test
  void testDeserializeRejectsDisallowedTopLevelClass() throws Exception {
    final ByteArrayOutputStream bytesOut = new ByteArrayOutputStream();
    try (ObjectOutputStream oos = new ObjectOutputStream(bytesOut)) {
      // Not on the DESERIALIZE_FILTER allowlist - simulates an attacker substituting
      // an entirely different top-level class for the expected model.
      oos.writeObject(new java.util.ArrayList<>());
    }

    Assertions.assertThrows(InvalidClassException.class, () ->
        BaseModel.deserialize(ChunkerModel.class, new ByteArrayInputStream(bytesOut.toByteArray())));
  }

  @Test
  void testBaseModelDoesNotReferenceObjectInputFilter() throws Exception {
    // java.io.ObjectInputFilter is not available on Android, so BaseModel itself
    // must not reference it - otherwise every model fails to load there.
    // See: https://github.com/GrapheneOS/SpeechServices/issues/32
    final String bytecode;
    try (InputStream in = BaseModel.class.getResourceAsStream("BaseModel.class")) {
      Assertions.assertNotNull(in);
      bytecode = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
    }
    Assertions.assertFalse(bytecode.contains("java/io/ObjectInputFilter"));
  }

  @Test
  void testSerializeWritesTheManifestFirst() throws IOException {
    final ByteArrayOutputStream bytesOut = new ByteArrayOutputStream();
    model.serialize(bytesOut);

    final List<String> entries = new ArrayList<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytesOut.toByteArray()))) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        entries.add(entry.getName());
      }
    }
    Assertions.assertTrue(entries.size() > 1, entries.toString());
    Assertions.assertEquals("manifest.properties", entries.get(0), entries.toString());
  }

  @Test
  void testManifestFirstDoesNotRewind() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    model.serialize(bytes);
    InputStream in = new ByteArrayInputStream(bytes.toByteArray()) {
      @Override
      public void reset() {
        Assertions.fail("A model with its manifest first should load in one pass");
      }
    };

    Assertions.assertEquals(model.getLanguage(), new ChunkerModel(in).getLanguage());
  }

  @Test
  void testManifestFirstDoesNotGrowInputBuffer() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    model.serialize(bytes);
    int bufferSize = 512;
    Assertions.assertTrue(bytes.size() > bufferSize, "Model must require multiple buffer fills");

    try (var in = new BufferedInputStream(new ByteArrayInputStream(bytes.toByteArray()), bufferSize) {
      int capacity() {
        return buf.length;
      }
    }) {
      // Keep the buffer accessible after the model closes its input.
      new ChunkerModel(new UncloseableInputStream(in));
      Assertions.assertEquals(bufferSize, in.capacity());
    }
  }

  @Test
  void testMissingManifest() {
    InvalidFormatException error = Assertions.assertThrows(InvalidFormatException.class,
        () -> new ChunkerModel(InputStream.nullInputStream()));
    Assertions.assertEquals("Missing the manifest.properties!", error.getMessage());
  }

  @Test
  void testManifestFirstOpensUrlOnce(@TempDir Path directory) throws IOException {
    Path file = directory.resolve("chunker.bin");
    model.serialize(file);

    Assertions.assertEquals(model.getLanguage(), loadFromUrl(file, 1).getLanguage());
  }

  @Test
  void testArtifactsBeforeManifest(@TempDir Path directory) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    model.serialize(bytes);
    Path file = directory.resolve("chunker.bin");
    byte[] payload = "before manifest".getBytes(StandardCharsets.UTF_8);
    try (ZipInputStream original = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()));
         ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
      out.putNextEntry(new ZipEntry("extra.txt"));
      out.write(payload);
      ZipEntry entry;
      while ((entry = original.getNextEntry()) != null) {
        out.putNextEntry(new ZipEntry(entry.getName()));
        original.transferTo(out);
      }
    }

    Assertions.assertArrayEquals(payload, new ChunkerModel(file).getArtifact("extra.txt"));
    Assertions.assertArrayEquals(payload, loadFromUrl(file, 2).getArtifact("extra.txt"));
    try (InputStream in = Files.newInputStream(file)) {
      Assertions.assertArrayEquals(payload, new ChunkerModel(in).getArtifact("extra.txt"));
    }
  }

  private static ChunkerModel loadFromUrl(Path file, int expectedOpens) throws IOException {
    var handler = new URLStreamHandler() {
      int opens;

      @Override
      protected URLConnection openConnection(URL url) throws IOException {
        opens++;
        return file.toUri().toURL().openConnection();
      }
    };

    ChunkerModel loaded = new ChunkerModel(URL.of(URI.create("test:/chunker.bin"), handler));
    Assertions.assertEquals(expectedOpens, handler.opens);
    return loaded;
  }

  @ParameterizedTest
  @ValueSource(strings = {"manifest.properties", "payload.txt"})
  void testLoadRejectsAnArtifactThatInflatesFarBeyondItsArchive(String entryName)
      throws IOException {
    final ByteArrayOutputStream bytesOut = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytesOut)) {
      if (!"manifest.properties".equals(entryName)) {
        zip.putNextEntry(new ZipEntry("manifest.properties"));
        zip.write("Manifest-Version=1.0\nLanguage=en\n".getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
      zip.putNextEntry(new ZipEntry(entryName));
      final byte[] zeros = new byte[1024 * 1024];
      for (int i = 0; i < 32; i++) {
        zip.write(zeros);
      }
      zip.closeEntry();
    }
    final byte[] archive = bytesOut.toByteArray();

    final InvalidFormatException e = Assertions.assertThrows(InvalidFormatException.class,
        () -> new ChunkerModel(new ByteArrayInputStream(archive)));
    Assertions.assertTrue(e.getMessage().contains("compression ratio"), e.getMessage());
  }
}
