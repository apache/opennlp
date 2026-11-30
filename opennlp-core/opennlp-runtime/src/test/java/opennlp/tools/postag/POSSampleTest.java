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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.ObjectOutput;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import opennlp.tools.util.InvalidFormatException;

/**
 * Tests for the {@link POSSample} class.
 */
public class POSSampleTest {

  @Test
  void testEquals() throws InvalidFormatException {
    Assertions.assertNotSame(createGoldSample(), createGoldSample());
    Assertions.assertEquals(createGoldSample(), createGoldSample());
    Assertions.assertNotEquals(createPredSample(), createGoldSample());
    Assertions.assertNotEquals(new Object(), createPredSample());
  }

  static POSSample createGoldSample() throws InvalidFormatException {
    String sentence = "the_DT stories_NNS about_IN well-heeled_JJ "
        + "communities_NNS and_CC developers_NNS";
    return POSSample.parse(sentence);
  }

  static POSSample createPredSample() throws InvalidFormatException {
    String sentence = "the_DT stories_NNS about_NNS well-heeled_JJ "
        + "communities_NNS and_CC developers_CC";
    return POSSample.parse(sentence);
  }

  @Test
  void testPOSSampleSerDe() throws IOException {
    POSSample posSample = createGoldSample();
    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
    ObjectOutput out = new ObjectOutputStream(byteArrayOutputStream);
    out.writeObject(posSample);
    out.flush();
    byte[] bytes = byteArrayOutputStream.toByteArray();

    ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(bytes);
    ObjectInput objectInput = new ObjectInputStream(byteArrayInputStream);

    POSSample deSerializedPOSSample = null;
    try {
      deSerializedPOSSample = (POSSample) objectInput.readObject();
    } catch (ClassNotFoundException e) {
      // do nothing
    }

    Assertions.assertNotNull(deSerializedPOSSample);
    Assertions.assertArrayEquals(posSample.getAdditionalContext(),
        deSerializedPOSSample.getAdditionalContext());
    Assertions.assertArrayEquals(posSample.getSentence(), deSerializedPOSSample.getSentence());
    Assertions.assertArrayEquals(posSample.getTags(), deSerializedPOSSample.getTags());
  }

  /**
   * Tests if it can parse a valid token_tag sentence.
   */
  @Test
  void testParse() throws InvalidFormatException {
    String sentence = "the_DT stories_NNS about_IN well-heeled_JJ " +
        "communities_NNS and_CC developers_NNS";
    POSSample sample = POSSample.parse(sentence);
    Assertions.assertEquals(sentence, sample.toString());
  }

  /**
   * Tests if it can parse an empty {@link String}.
   */
  @Test
  void testParseEmptyString() throws InvalidFormatException {
    String sentence = "";

    POSSample sample = POSSample.parse(sentence);

    Assertions.assertEquals(0, sample.getSentence().length);
    Assertions.assertEquals(0, sample.getTags().length);
  }

  /**
   * Tests that parsing an empty token throws {@link InvalidFormatException}.
   */
  @Test
  void testParseEmtpyToken() {
    String sentence = "the_DT _NNS";
    Assertions.assertThrows(InvalidFormatException.class, () -> POSSample.parse(sentence));
  }

  /**
   * Tests that parsing an empty tag throws {@link InvalidFormatException}.
   */
  @Test
  void testParseEmtpyTag() {
    String sentence = "the_DT stories_";
    Assertions.assertThrows(InvalidFormatException.class, () -> POSSample.parse(sentence));
  }

  /**
   * Tests if an exception is thrown if there is only a token/tag
   * in the sentence.
   */
  @Test
  void testParseWithError() {
    String sentence = "the_DT stories";

    try {
      POSSample.parse(sentence);
    } catch (InvalidFormatException e) {
      return;
    }

    Assertions.fail();
  }

  // --- Tests for parse(String, char) with custom separator ---

  /**
   * Tests that the default separator ('_') constant is accessible and correct.
   */
  @Test
  void testDefaultSeparatorChar() {
    Assertions.assertEquals('_', POSSample.DEFAULT_SEPARATOR_CHAR);
  }

  /**
   * Tests that parse(String, char) with the default separator ('_') produces
   * the same result as the zero-arg overload.
   */
  @Test
  void testParseWithDefaultSeparatorIsEquivalent() throws InvalidFormatException {
    String sentence = "the_DT stories_NNS about_IN";
    POSSample fromDefault = POSSample.parse(sentence);
    POSSample fromExplicit = POSSample.parse(sentence, POSSample.DEFAULT_SEPARATOR_CHAR);
    Assertions.assertEquals(fromDefault, fromExplicit);
  }

  /**
   * Tests that parse(String, char) handles a custom separator character ('/')
   * and correctly splits tokens of the form {@code word/tag}.
   */
  @Test
  void testParseWithCustomSeparatorSlash() throws InvalidFormatException {
    // "/" is used in some corpora as the word/tag separator
    String sentence = "the/DT stories/NNS about/IN";
    POSSample sample = POSSample.parse(sentence, '/');

    Assertions.assertArrayEquals(new String[]{"the", "stories", "about"}, sample.getSentence());
    Assertions.assertArrayEquals(new String[]{"DT", "NNS", "IN"}, sample.getTags());
  }

  /**
   * Tests that parse(String, char) uses the *last* occurrence of the separator
   * so that tokens containing the separator character in the word part are handled correctly.
   */
  @Test
  void testParseWithCustomSeparatorWordContainsSeparator() throws InvalidFormatException {
    // word "well/heeled" contains '/' but the last '/' is the separator
    String sentence = "well/heeled/JJ";
    POSSample sample = POSSample.parse(sentence, '/');

    Assertions.assertEquals("well/heeled", sample.getSentence()[0]);
    Assertions.assertEquals("JJ", sample.getTags()[0]);
  }

  /**
   * Tests that parse(String, char) throws {@link InvalidFormatException} when a token
   * does not contain the specified custom separator.
   */
  @Test
  void testParseWithCustomSeparatorMissing() {
    // tokens use '_' but we tell it to expect '/'
    String sentence = "the_DT stories_NNS";
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse(sentence, '/'));
  }

  /**
   * Tests parse(String, char) on an empty input string.
   */
  @Test
  void testParseEmptyStringWithCustomSeparator() throws InvalidFormatException {
    POSSample sample = POSSample.parse("", '/');
    Assertions.assertEquals(0, sample.getSentence().length);
    Assertions.assertEquals(0, sample.getTags().length);
  }

  /**
   * Tests that parse(String, char) rejects whitespace separator characters.
   */
  @Test
  void testParseWithWhitespaceSeparatorThrows() {
    Assertions.assertThrows(IllegalArgumentException.class,
        () -> POSSample.parse("the DT", ' '));
    Assertions.assertThrows(IllegalArgumentException.class,
        () -> POSSample.parse("the\tDT", '\t'));
    Assertions.assertThrows(IllegalArgumentException.class,
        () -> POSSample.parse("the\u00A0DT", '\u00A0'));
  }

  /**
   * Tests that {@link POSSample#toString()} continues to output underscore separators
   * even when parsed with a custom separator.
   */
  @Test
  void testCustomSeparatorToStringUsesUnderscore() throws InvalidFormatException {
    POSSample sample = POSSample.parse("the/DT stories/NNS about/IN", '/');
    Assertions.assertEquals("the_DT stories_NNS about_IN", sample.toString());
  }

  /**
   * Tests that {@link POSSample#parse(String, char)} throws {@link InvalidFormatException}
   * when splitting leaves an empty word or tag, including separator collisions inside tags.
   */
  @Test
  void testParseWithCustomSeparatorEmptyWordOrTagThrows() {
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("the/DT /NNS", '/'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("the/DT stories/", '/'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("-LRB-", '-'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("-LRB---LRB-", '-'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("foo-LRB-", '-'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse(":", ':'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse(":NN", ':'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("foo:", ':'));
    Assertions.assertThrows(InvalidFormatException.class,
        () -> POSSample.parse("::", ':'));
  }
}
