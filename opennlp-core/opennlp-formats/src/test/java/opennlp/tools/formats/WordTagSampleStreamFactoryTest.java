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

package opennlp.tools.formats;

import java.io.IOException;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.cmdline.ObjectStreamFactory;
import opennlp.tools.cmdline.StreamFactoryRegistry;
import opennlp.tools.cmdline.TerminateToolException;
import opennlp.tools.postag.POSSample;
import opennlp.tools.util.ObjectStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class WordTagSampleStreamFactoryTest extends
        AbstractSampleStreamFactoryTest<POSSample, WordTagSampleStreamFactory.Parameters> {

  private static final String SAMPLE_01 = "word-tags-01.sample";
  private static final String SAMPLE_SLASH_01 = "word-tags-slash-01.sample";
  
  // SUT
  private WordTagSampleStreamFactory factory;

  private String sampleFileFullPath;
  private String sampleSlashFileFullPath;

  @Override
  protected AbstractSampleStreamFactory<POSSample, WordTagSampleStreamFactory.Parameters> getFactory() {
    return factory;
  }

  @Override
  protected String getDataFilePath() {
    return sampleFileFullPath;
  }

  @BeforeAll
  static void initEnv() {
    WordTagSampleStreamFactory.registerFactory();
  }

  @BeforeEach
  void setUp() {
    ObjectStreamFactory<POSSample, WordTagSampleStreamFactory.Parameters> f =
            StreamFactoryRegistry.getFactory(POSSample.class, StreamFactoryRegistry.DEFAULT_FORMAT);
    assertInstanceOf(WordTagSampleStreamFactory.class, f);
    factory = (WordTagSampleStreamFactory) f;
    assertEquals(WordTagSampleStreamFactory.Parameters.class, factory.params);
    sampleFileFullPath = getResourceWithoutPrefix(FORMAT_SAMPLE_DIR + SAMPLE_01).getPath();
    sampleSlashFileFullPath = getResourceWithoutPrefix(FORMAT_SAMPLE_DIR + SAMPLE_SLASH_01).getPath();
  }

  @Test
  void testCreateWithValidParameter() throws IOException {
    try (ObjectStream<POSSample> stream = factory.create(
            new String[]{"-data", sampleFileFullPath})) {
      POSSample sample = stream.read();
      assertNotNull(sample);
      assertNotNull(sample.getTags());
      assertEquals(6, sample.getTags().length);
      assertNotNull(sample.getSentence());
      assertEquals(6, sample.getSentence().length);
    }
  }

  /**
   * Tests that the factory correctly uses the custom separator character
   * supplied via the {@code -separator} CLI argument.
   */
  @Test
  void testCreateWithCustomSeparator() throws IOException {
    try (ObjectStream<POSSample> stream = factory.create(
            new String[]{"-data", sampleSlashFileFullPath, "-separator", "/"})) {
      POSSample sample = stream.read();
      assertNotNull(sample);
      assertArrayEquals(new String[]{"The", "day", "has", "just", "started", "."},
          sample.getSentence());
      assertArrayEquals(new String[]{"DT", "NN", "VBZ", "RB", "VBN", "."},
          sample.getTags());
    }
  }

  /**
   * Tests that invalid {@code -separator} CLI values (empty, multi-character,
   * or whitespace) fail fast with {@link TerminateToolException}.
   */
  @ParameterizedTest
  @ValueSource(strings = {"", "//", "ab", " ", "\t"})
  void testCreateWithInvalidSeparator(String separator) {
    TerminateToolException ex = assertThrows(TerminateToolException.class, () -> {
      try (ObjectStream<POSSample> stream = factory.create(
              new String[]{"-data", sampleFileFullPath, "-separator", separator})) {
        stream.read();
      }
    });
    assertEquals(1, ex.getCode());
  }

}
