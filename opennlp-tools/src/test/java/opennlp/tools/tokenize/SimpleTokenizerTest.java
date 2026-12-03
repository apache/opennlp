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

package opennlp.tools.tokenize;

import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import opennlp.tools.util.Span;

/**
 * Tests for the {@link SimpleTokenizer} class.
 */
public class SimpleTokenizerTest {

  // The SimpleTokenizer is thread safe
  private final SimpleTokenizer mTokenizer = SimpleTokenizer.INSTANCE;

  @AfterEach
  void resetKeepNewLines() {
    mTokenizer.setKeepNewLines(false);
  }

  /**
   * Tests if it can tokenize whitespace separated tokens.
   */
  @Test
  void testWhitespaceTokenization() {

    String text = "a b c  d     e                f    ";

    String[] tokenizedText = mTokenizer.tokenize(text);

    Assertions.assertEquals("a", tokenizedText[0]);
    Assertions.assertEquals("b", tokenizedText[1]);
    Assertions.assertEquals("c", tokenizedText[2]);
    Assertions.assertEquals("d", tokenizedText[3]);
    Assertions.assertEquals("e", tokenizedText[4]);
    Assertions.assertEquals("f", tokenizedText[5]);

    Assertions.assertEquals(6, tokenizedText.length);
  }

  /**
   * Tests if it can tokenize a word and a dot.
   */
  @Test
  void testWordDotTokenization() {
    String text = "a.";

    String[] tokenizedText = mTokenizer.tokenize(text);

    Assertions.assertEquals("a", tokenizedText[0]);
    Assertions.assertEquals(".", tokenizedText[1]);
    Assertions.assertEquals(2, tokenizedText.length);
  }

  /**
   * Tests if it can tokenize a word and numeric.
   */
  @Test
  void testWordNumericTokeniztation() {
    String text = "305KW";

    String[] tokenizedText = mTokenizer.tokenize(text);

    Assertions.assertEquals("305", tokenizedText[0]);
    Assertions.assertEquals("KW", tokenizedText[1]);
    Assertions.assertEquals(2, tokenizedText.length);
  }

  @Test
  void testWordWithOtherTokenization() {
    String text = "rebecca.sleep()";

    String[] tokenizedText = mTokenizer.tokenize(text);

    Assertions.assertEquals("rebecca", tokenizedText[0]);
    Assertions.assertEquals(".", tokenizedText[1]);
    Assertions.assertEquals("sleep", tokenizedText[2]);
    Assertions.assertEquals("(", tokenizedText[3]);
    Assertions.assertEquals(")", tokenizedText[4]);
    Assertions.assertEquals(5, tokenizedText.length);
  }

  @Test
  void testTokenizationOfStringWithUnixNewLineTokens() {
    SimpleTokenizer tokenizer = SimpleTokenizer.INSTANCE;
    tokenizer.setKeepNewLines(true);

    Assertions.assertEquals(2, tokenizer.tokenize("a\n").length);
    Assertions.assertArrayEquals(new String[] {"a", "\n"}, tokenizer.tokenize("a\n"));

    Assertions.assertEquals(3, tokenizer.tokenize("a\nb").length);
    Assertions.assertArrayEquals(new String[] {"a", "\n", "b"}, tokenizer.tokenize("a\nb"));

    Assertions.assertEquals(4, tokenizer.tokenize("a\n\n b").length);
    Assertions.assertArrayEquals(new String[] {"a", "\n", "\n", "b"}, tokenizer.tokenize("a\n\n b"));

    Assertions.assertEquals(7, tokenizer.tokenize("a\n\n b\n\n c").length);
    Assertions.assertArrayEquals(new String[] {"a", "\n", "\n", "b", "\n", "\n", "c"},
        tokenizer.tokenize("a\n\n b\n\n c"));
  }

  @Test
  void testTokenizationOfStringWithWindowsNewLineTokens() {
    SimpleTokenizer tokenizer = SimpleTokenizer.INSTANCE;
    tokenizer.setKeepNewLines(true);

    Assertions.assertEquals(3, tokenizer.tokenize("a\r\n").length);
    Assertions.assertArrayEquals(new String[] {"a", "\r", "\n"}, tokenizer.tokenize("a\r\n"));

    Assertions.assertEquals(4, tokenizer.tokenize("a\r\nb").length);
    Assertions.assertArrayEquals(new String[] {"a", "\r", "\n", "b"}, tokenizer.tokenize("a\r\nb"));

    Assertions.assertEquals(6, tokenizer.tokenize("a\r\n\r\n b").length);
    Assertions.assertArrayEquals(new String[] {"a", "\r", "\n", "\r", "\n", "b"}, tokenizer
        .tokenize("a\r\n\r\n b"));

    Assertions.assertEquals(11, tokenizer.tokenize("a\r\n\r\n b\r\n\r\n c").length);
    Assertions.assertArrayEquals(new String[] {"a", "\r", "\n", "\r", "\n", "b", "\r", "\n", "\r", "\n", "c"},
        tokenizer.tokenize("a\r\n\r\n b\r\n\r\n c"));
  }

  /**
   * Tests if it can tokenize a word containing a non-spacing character
   * like Arabic Damma Unicode Character “◌ُ” (U+064F)
   */
  @Test
  void testNonSpacingLetters() {
    String text = "تمّ طُوّر المشروع بنجاح."; //In Arabic: "The project was developed successfully."

    String[] tokenizedText = mTokenizer.tokenize(text);

    Assertions.assertEquals(5, tokenizedText.length);
    Assertions.assertEquals("تمّ", tokenizedText[0]);
    Assertions.assertEquals("طُوّر", tokenizedText[1]);
    Assertions.assertEquals("المشروع", tokenizedText[2]);
    Assertions.assertEquals("بنجاح", tokenizedText[3]);
    Assertions.assertEquals(".", tokenizedText[4]);
  }

  static Stream<Arguments> lineSeparators() {
    return Stream.of(
        Arguments.of('\n', new String[] {"a", "\n", "b"}),
        Arguments.of('\r', new String[] {"a", "\r", "b"}),
        Arguments.of('\u2028', new String[] {"a", "b"}),
        Arguments.of('\u2029', new String[] {"a", "b"}));
  }

  @ParameterizedTest
  @MethodSource("lineSeparators")
  void testLineSeparators(char lineBreak, String[] expectedWithKeepNewLines) {
    String input = "a" + lineBreak + "b";

    mTokenizer.setKeepNewLines(false);
    Assertions.assertArrayEquals(new String[] {"a", "b"}, mTokenizer.tokenize(input));
    mTokenizer.setKeepNewLines(true);
    Assertions.assertArrayEquals(expectedWithKeepNewLines, mTokenizer.tokenize(input));
  }

  /**
   * Provides inputs containing retained line breaks together with the expected token spans.
   *
   * @return The test cases: a case name, the input text, and the expected spans.
   */
  static Stream<Arguments> retainedLineBreakSpans() {
    return Stream.of(
        Arguments.of("leading LF", "\nab",
            new Span[] {new Span(0, 1), new Span(1, 3)}),
        Arguments.of("leading CRLF", "\r\nab",
            new Span[] {new Span(0, 1), new Span(1, 2), new Span(2, 4)}),
        Arguments.of("trailing LF", "ab\n",
            new Span[] {new Span(0, 2), new Span(2, 3)}),
        Arguments.of("trailing CRLF", "ab\r\n",
            new Span[] {new Span(0, 2), new Span(2, 3), new Span(3, 4)}),
        Arguments.of("internal CRLF", "ab\r\ncd",
            new Span[] {new Span(0, 2), new Span(2, 3), new Span(3, 4), new Span(4, 6)}),
        Arguments.of("break after space", "ab \n cd",
            new Span[] {new Span(0, 2), new Span(3, 4), new Span(5, 7)}),
        Arguments.of("break after space and tab", "ab \t\ncd",
            new Span[] {new Span(0, 2), new Span(4, 5), new Span(5, 7)}),
        Arguments.of("consecutive breaks", "ab\n\ncd",
            new Span[] {new Span(0, 2), new Span(2, 3), new Span(3, 4), new Span(4, 6)}),
        Arguments.of("breaks separated by spaces", "ab \n \n cd",
            new Span[] {new Span(0, 2), new Span(3, 4), new Span(5, 6), new Span(7, 9)}),
        Arguments.of("only breaks", "\r\n",
            new Span[] {new Span(0, 1), new Span(1, 2)}));
  }

  /**
   * Tests that retained line breaks are reported at their own character offsets,
   * including leading breaks and breaks preceded by whitespace.
   *
   * @param name The case name.
   * @param input The text to tokenize.
   * @param expected The expected token spans.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("retainedLineBreakSpans")
  void testRetainedLineBreakSpans(String name, String input, Span[] expected) {
    mTokenizer.setKeepNewLines(true);

    Assertions.assertArrayEquals(expected, mTokenizer.tokenizePos(input));
    Assertions.assertArrayEquals(Span.spansToStrings(expected, input), mTokenizer.tokenize(input));
  }
}
