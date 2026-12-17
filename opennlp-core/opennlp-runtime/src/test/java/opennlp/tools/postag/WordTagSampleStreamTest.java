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

package opennlp.tools.postag;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import opennlp.tools.util.CollectionObjectStream;

/**
 * Tests for the {@link WordTagSampleStream} class.
 */
public class WordTagSampleStreamTest {

  @Test
  void testParseSimpleSample() throws IOException {

    Collection<String> sampleString = new ArrayList<>(1);
    sampleString.add("This_x1 is_x2 a_x3 test_x4 sentence_x5 ._x6");

    try (WordTagSampleStream stream =
             new WordTagSampleStream(new CollectionObjectStream<>(sampleString))) {
      POSSample sample = stream.read();
      String[] words = sample.getSentence();

      Assertions.assertEquals("This", words[0]);
      Assertions.assertEquals("is", words[1]);
      Assertions.assertEquals("a", words[2]);
      Assertions.assertEquals("test", words[3]);
      Assertions.assertEquals("sentence", words[4]);
      Assertions.assertEquals(".", words[5]);

      String[] tags = sample.getTags();
      Assertions.assertEquals("x1", tags[0]);
      Assertions.assertEquals("x2", tags[1]);
      Assertions.assertEquals("x3", tags[2]);
      Assertions.assertEquals("x4", tags[3]);
      Assertions.assertEquals("x5", tags[4]);
      Assertions.assertEquals("x6", tags[5]);

      Assertions.assertNull(stream.read());
      stream.reset();
      Assertions.assertNotNull(stream.read());
    }
  }

  /**
   * Tests that {@link WordTagSampleStream} correctly reads POS samples when
   * a custom separator character is specified.
   */
  @Test
  void testParseSimpleSampleWithCustomSeparator() throws IOException {

    Collection<String> sampleString = new ArrayList<>(1);
    // Use '/' as the separator instead of '_'
    sampleString.add("This/x1 is/x2 a/x3 test/x4 sentence/x5 ./x6");

    try (WordTagSampleStream stream =
             new WordTagSampleStream(new CollectionObjectStream<>(sampleString), '/')) {
      POSSample sample = stream.read();
      String[] words = sample.getSentence();

      Assertions.assertEquals("This", words[0]);
      Assertions.assertEquals("is", words[1]);
      Assertions.assertEquals("a", words[2]);
      Assertions.assertEquals("test", words[3]);
      Assertions.assertEquals("sentence", words[4]);
      Assertions.assertEquals(".", words[5]);

      String[] tags = sample.getTags();
      Assertions.assertEquals("x1", tags[0]);
      Assertions.assertEquals("x2", tags[1]);
      Assertions.assertEquals("x3", tags[2]);
      Assertions.assertEquals("x4", tags[3]);
      Assertions.assertEquals("x5", tags[4]);
      Assertions.assertEquals("x6", tags[5]);

      Assertions.assertNull(stream.read());
    }
  }

  /**
   * Tests that a malformed line (missing the custom separator) results in an
   * empty {@link POSSample} rather than an exception, consistent with existing
   * error-recovery behaviour.
   */
  @Test
  void testParseInvalidLineWithCustomSeparatorYieldsEmptySample() throws IOException {

    Collection<String> sampleString = new ArrayList<>(1);
    // tokens have '_' but we expect '/', so parsing should fail gracefully
    sampleString.add("the_DT stories_NNS");

    try (WordTagSampleStream stream =
             new WordTagSampleStream(new CollectionObjectStream<>(sampleString), '/')) {
      POSSample sample = stream.read();
      Assertions.assertNotNull(sample);
      Assertions.assertEquals(0, sample.getSentence().length);
      Assertions.assertEquals(0, sample.getTags().length);
    }
  }

  /**
   * Tests that creating {@link WordTagSampleStream} with a whitespace separator
   * fails fast with {@link IllegalArgumentException}.
   */
  @Test
  void testConstructorRejectsWhitespaceSeparator() {
    Collection<String> sampleString = new ArrayList<>(1);
    sampleString.add("the DT");
    Assertions.assertThrows(IllegalArgumentException.class,
        () -> new WordTagSampleStream(new CollectionObjectStream<>(sampleString), ' '));
  }

  /**
   * Tests that custom separator tokens with empty words or tags produce an empty sample.
   */
  @Test
  void testReadWithEmptyWordOrTagCustomSeparator() throws IOException {
    Collection<String> sampleString = new ArrayList<>(2);
    sampleString.add("the/DT /NNS");
    sampleString.add("the/DT stories/");
    try (WordTagSampleStream stream =
             new WordTagSampleStream(new CollectionObjectStream<>(sampleString), '/')) {
      POSSample first = stream.read();
      Assertions.assertNotNull(first);
      Assertions.assertEquals(0, first.getSentence().length);
      Assertions.assertEquals(0, first.getTags().length);
      POSSample second = stream.read();
      Assertions.assertNotNull(second);
      Assertions.assertEquals(0, second.getSentence().length);
      Assertions.assertEquals(0, second.getTags().length);
    }
  }
}
