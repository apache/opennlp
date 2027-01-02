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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import opennlp.tools.ResetWhitespaceMode;
import opennlp.tools.util.Span;
import opennlp.tools.util.WhitespaceMode;

/**
 * Tests for the {@link TokenizerPTB} class.
 */
@ResetWhitespaceMode
public class TokenizerPTBTest {

  private final TokenizerPTB mTokenizer = TokenizerPTB.newInstance(false);

  private static Stream<Arguments> tokenizeCases() {
    return Stream.of(
        Arguments.of("Hello, world!", new String[]{"Hello", ",", "world", "!"}),
        Arguments.of("children's", new String[]{"children", "'s"}),
        Arguments.of("it's", new String[]{"it", "'s"}),
        Arguments.of("I'm", new String[]{"I", "'m"}),
        Arguments.of("he'll", new String[]{"he", "'ll"}),
        Arguments.of("we're", new String[]{"we", "'re"}),
        Arguments.of("they've", new String[]{"they", "'ve"}),
        Arguments.of("he'd", new String[]{"he", "'d"}),
        Arguments.of("don't", new String[]{"do", "n't"}),
        Arguments.of("can't", new String[]{"ca", "n't"}),
        Arguments.of("won't", new String[]{"wo", "n't"}),
        Arguments.of("cannot", new String[]{"can", "not"}),
        Arguments.of("Cannot", new String[]{"Can", "not"}),
        Arguments.of("CANNOT", new String[]{"CAN", "NOT"}),
        Arguments.of("CAN'T", new String[]{"CA", "N'T"}),
        Arguments.of("DON'T", new String[]{"DO", "N'T"}),
        Arguments.of("WE'RE", new String[]{"WE", "'RE"}),
        Arguments.of("HE'LL", new String[]{"HE", "'LL"}),
        Arguments.of("THEY'VE", new String[]{"THEY", "'VE"}),
        Arguments.of("HE'D", new String[]{"HE", "'D"}),
        Arguments.of("I'M", new String[]{"I", "'M"}),
        Arguments.of("IT'S", new String[]{"IT", "'S"}),
        Arguments.of("Can't,", new String[]{"Ca", "n't", ","}),
        // Classic Penn Treebank word splits and curly apostrophe contractions
        Arguments.of("gonna", new String[]{"gon", "na"}),
        Arguments.of("Gotta", new String[]{"Got", "ta"}),
        Arguments.of("WANNA", new String[]{"WAN", "NA"}),
        Arguments.of("lemme", new String[]{"lem", "me"}),
        Arguments.of("gimme", new String[]{"gim", "me"}),
        Arguments.of("'tis", new String[]{"'t", "is"}),
        Arguments.of("'Twas", new String[]{"'T", "was"}),
        Arguments.of("\u2019tis", new String[]{"\u2019t", "is"}),
        Arguments.of("don\u2019t", new String[]{"do", "n\u2019t"}),
        Arguments.of("it\u2019s", new String[]{"it", "\u2019s"}),
        // Single quotes and quoted contractions
        Arguments.of("'hello'", new String[]{"'", "hello", "'"}),
        Arguments.of("'don't'", new String[]{"'", "do", "n't", "'"}),
        Arguments.of("\u2018don\u2019t\u2019", new String[]{"\u2018", "do", "n\u2019t", "\u2019"}),
        Arguments.of("''tis'", new String[]{"'", "'t", "is", "'"}),
        Arguments.of("``hello''", new String[]{"``", "hello", "''"}),
        Arguments.of("\u201Chello\u201D", new String[]{"\u201C", "hello", "\u201D"}),
        // Mid-sentence abbreviations vs. sentence-final periods
        Arguments.of("Mr. Smith went home.",
            new String[]{"Mr.", "Smith", "went", "home", "."}),
        Arguments.of("Dr. Jones visited the U.S.A. yesterday.",
            new String[]{"Dr.", "Jones", "visited", "the", "U.S.A.", "yesterday", "."}),
        Arguments.of("He lives in the U.S.A.",
            new String[]{"He", "lives", "in", "the", "U.S.A", "."}),
        Arguments.of("He said \"hello.\"",
            new String[]{"He", "said", "\"", "hello", ".", "\""}),
        Arguments.of("(done.)", new String[]{"(", "done", ".", ")"}),
        // Numbers and hyphens
        Arguments.of("3,000", new String[]{"3,000"}),
        Arguments.of("3,000.5", new String[]{"3,000.5"}),
        Arguments.of("3.14", new String[]{"3.14"}),
        Arguments.of(".5", new String[]{".5"}),
        Arguments.of("co-worker", new String[]{"co-worker"}),
        // Ellipsis and dashes
        Arguments.of("Wait...", new String[]{"Wait", "..."}),
        Arguments.of("Wait... what?", new String[]{"Wait", "...", "what", "?"}),
        Arguments.of("Wait\u2026", new String[]{"Wait", "\u2026"}),
        Arguments.of("--foo", new String[]{"--", "foo"}),
        Arguments.of("foo--bar", new String[]{"foo", "--", "bar"}),
        Arguments.of("foo\u2014bar", new String[]{"foo", "\u2014", "bar"}),
        Arguments.of("foo\u2013bar", new String[]{"foo", "\u2013", "bar"}),
        // Internal punctuation
        Arguments.of("foo,bar", new String[]{"foo", ",", "bar"}),
        Arguments.of("foo;bar", new String[]{"foo", ";", "bar"}),
        Arguments.of("foo:bar", new String[]{"foo", ":", "bar"}),
        Arguments.of("foo(bar)", new String[]{"foo", "(", "bar", ")"}),
        Arguments.of("hello/world", new String[]{"hello", "/", "world"}),
        Arguments.of("foo,'don't'", new String[]{"foo", ",", "'", "do", "n't", "'"}),
        // Supplementary Unicode code points
        Arguments.of("Hello \uD83D\uDE00, world!",
            new String[]{"Hello", "\uD83D\uDE00", ",", "world", "!"}),
        Arguments.of("\uD801\uDC00's", new String[]{"\uD801\uDC00", "'s"}),
        // Miscellaneous
        Arguments.of("(hello)", new String[]{"(", "hello", ")"}),
        Arguments.of("\"hello\"", new String[]{"\"", "hello", "\""}),
        Arguments.of("Hello, world! This is a test.",
            new String[]{"Hello", ",", "world", "!", "This", "is", "a", "test", "."}),
        Arguments.of("", new String[]{})
    );
  }

  @ParameterizedTest
  @MethodSource("tokenizeCases")
  void testTokenize(String input, String[] expectedTokens) {
    TokenizerPTB tokenizer = TokenizerPTB.INSTANCE;
    Assertions.assertArrayEquals(expectedTokens, tokenizer.tokenize(input));
  }

  @ParameterizedTest
  @MethodSource("tokenizeCases")
  void testTokenizePos(String input, String[] expectedTokens) {
    TokenizerPTB tokenizer = TokenizerPTB.INSTANCE;
    Span[] spans = tokenizer.tokenizePos(input);
    Assertions.assertEquals(expectedTokens.length, spans.length);
    for (int i = 0; i < spans.length; i++) {
      Assertions.assertEquals(expectedTokens[i],
          input.substring(spans[i].getStart(), spans[i].getEnd()));
    }
  }

  @Test
  void testNullInputThrowsIllegalArgumentException() {
    IllegalArgumentException posEx = Assertions.assertThrows(
        IllegalArgumentException.class, () -> TokenizerPTB.INSTANCE.tokenizePos(null));
    Assertions.assertEquals("s must not be null", posEx.getMessage());

    IllegalArgumentException tokEx = Assertions.assertThrows(
        IllegalArgumentException.class, () -> TokenizerPTB.INSTANCE.tokenize(null));
    Assertions.assertEquals("s must not be null", tokEx.getMessage());
  }

  @Test
  void testKeepNewLines() {
    TokenizerPTB tokenizer = TokenizerPTB.newInstance(true);
    String[] tokens = tokenizer.tokenize("a\nb");
    Assertions.assertArrayEquals(new String[]{"a", "\n", "b"}, tokens);
  }

  @Test
  void testNewInstanceIsIndependent() {
    TokenizerPTB shared = TokenizerPTB.INSTANCE;
    TokenizerPTB own = TokenizerPTB.newInstance(true);
    own.setKeepNewLines(true);
    Assertions.assertArrayEquals(new String[]{"a", "\n", "b"}, own.tokenize("a\nb"));
    Assertions.assertArrayEquals(new String[]{"a", "b"}, shared.tokenize("a\nb"));
  }

  static Stream<Arguments> lineBreaks() {
    return Stream.of(
        Arguments.of('\n', new String[]{"a", "b"}, new String[]{"a", "\n", "b"}),
        Arguments.of('\r', new String[]{"a", "b"}, new String[]{"a", "\r", "b"}),
        Arguments.of('\u000B', new String[]{"a", "b"}, new String[]{"a", "b"}),
        Arguments.of('\f', new String[]{"a", "b"}, new String[]{"a", "b"}),
        Arguments.of('\u0085', new String[]{"a\u0085b"}, new String[]{"a\u0085b"}),
        Arguments.of('\u2028', new String[]{"a", "b"}, new String[]{"a", "b"}),
        Arguments.of('\u2029', new String[]{"a", "b"}, new String[]{"a", "b"}));
  }

  @ParameterizedTest
  @MethodSource("lineBreaks")
  void testLineBreaksInUnicodeAndLegacyModes(
      char lineBreak, String[] legacyDropping, String[] legacyKeeping) {
    String sep = String.valueOf(lineBreak);
    String input = "a" + sep + "b";

    mTokenizer.setKeepNewLines(false);
    Assertions.assertArrayEquals(new String[]{"a", "b"}, mTokenizer.tokenize(input));
    mTokenizer.setKeepNewLines(true);
    Assertions.assertArrayEquals(new String[]{"a", sep, "b"}, mTokenizer.tokenize(input));

    WhitespaceMode.setActive(WhitespaceMode.LEGACY);
    mTokenizer.setKeepNewLines(false);
    Assertions.assertArrayEquals(legacyDropping, mTokenizer.tokenize(input));
    mTokenizer.setKeepNewLines(true);
    Assertions.assertArrayEquals(legacyKeeping, mTokenizer.tokenize(input));
  }
}
