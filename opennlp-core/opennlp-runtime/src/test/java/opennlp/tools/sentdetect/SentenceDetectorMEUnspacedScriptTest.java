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

import java.util.Collections;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.dictionary.Dictionary;
import opennlp.tools.ml.model.MaxentModel;
import opennlp.tools.util.Span;
import opennlp.tools.util.StringList;

/**
 * Tests that {@link SentenceDetectorME} scores sentence boundaries of scripts that do not
 * separate sentences by whitespace, using a controlled model that accepts every candidate it is
 * asked about. A boundary is therefore found if and only if the detector offers it to the model.
 */
public class SentenceDetectorMEUnspacedScriptTest {

  private static final char[] EOS_CHARACTERS = {'.', '。'};

  /**
   * A {@link MaxentModel} that votes {@link SentenceDetectorME#SPLIT} for every candidate.
   */
  private static final class AlwaysSplitModel implements MaxentModel {

    @Override
    public double[] eval(String[] context) {
      return new double[] {1.0d, 0.0d};
    }

    @Override
    public double[] eval(String[] context, double[] probs) {
      return eval(context);
    }

    @Override
    public double[] eval(String[] context, float[] values) {
      return eval(context);
    }

    @Override
    public String getBestOutcome(double[] outcomes) {
      return getOutcome(outcomes[0] >= outcomes[1] ? 0 : 1);
    }

    @Override
    public String getAllOutcomes(double[] outcomes) {
      return SentenceDetectorME.SPLIT + "[" + outcomes[0] + "] "
          + SentenceDetectorME.NO_SPLIT + "[" + outcomes[1] + "]";
    }

    @Override
    public String getOutcome(int i) {
      return i == 0 ? SentenceDetectorME.SPLIT : SentenceDetectorME.NO_SPLIT;
    }

    @Override
    public int getIndex(String outcome) {
      return SentenceDetectorME.SPLIT.equals(outcome) ? 0 : 1;
    }

    @Override
    public int getNumOutcomes() {
      return 2;
    }
  }

  private static SentenceDetectorME detector(boolean useTokenEnd) {
    Dictionary abbreviations = new Dictionary();
    abbreviations.put(new StringList("z.B."));
    SentenceDetectorFactory factory =
        new SentenceDetectorFactory("jpn", useTokenEnd, abbreviations, EOS_CHARACTERS);
    return new SentenceDetectorME(
        new SentenceModel("jpn", new AlwaysSplitModel(), Collections.emptyMap(), factory));
  }

  private static void assertSpans(SentenceDetectorME sd, String text, String[] sentences,
      Span... spans) {
    Assertions.assertArrayEquals(spans, spanBounds(sd.sentPosDetect(text)),
        () -> "spans of: " + text);
    Assertions.assertArrayEquals(sentences, sd.sentDetect(text), () -> "sentences of: " + text);
    Assertions.assertEquals(sentences.length, sd.probs().length);
  }

  private static Span[] spanBounds(Span[] spans) {
    Span[] bounds = new Span[spans.length];
    for (int i = 0; i < spans.length; i++) {
      bounds[i] = new Span(spans[i].getStart(), spans[i].getEnd());
    }
    return bounds;
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void sameSentencesWithAndWithoutWhitespace(boolean useTokenEnd) {
    SentenceDetectorME sd = detector(useTokenEnd);
    String[] expected = {"京都です。", "大阪です。"};

    assertSpans(sd, "京都です。大阪です。", expected, new Span(0, 5), new Span(5, 10));
    assertSpans(sd, "京都です。 大阪です。", expected, new Span(0, 5), new Span(6, 11));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void boundaryStartsRightAfterTheTerminatorForSeveralSentences(boolean useTokenEnd) {
    assertSpans(detector(useTokenEnd), "京都です。大阪です。奈良です。",
        new String[] {"京都です。", "大阪です。", "奈良です。"},
        new Span(0, 5), new Span(5, 10), new Span(10, 15));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void sentenceWithoutTerminatorStartsRightAfterTheDelimiter(boolean useTokenEnd) {
    assertSpans(detector(useTokenEnd), "京都です。大阪です",
        new String[] {"京都です。", "大阪です"}, new Span(0, 5), new Span(5, 9));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void newlineLaterInTheTextStaysASentenceSeparator(boolean useTokenEnd) {
    assertSpans(detector(useTokenEnd), "京都です。大阪です。\n奈良です。",
        new String[] {"京都です。", "大阪です。", "奈良です。"},
        new Span(0, 5), new Span(5, 10), new Span(11, 16));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ص.ب.", "ת.ד.", "ड.स."})
  void abbreviationsOfOtherScriptsWithoutLetterCaseAreNotSplit(String abbreviation) {
    assertSpans(detector(true), abbreviation, new String[] {abbreviation},
        new Span(0, abbreviation.length()));
    assertSpans(detector(false), abbreviation, new String[] {abbreviation},
        new Span(0, abbreviation.length()));
  }

  @Test
  void quotesStayWithTheirSentenceWhenTheTokenEndIsUsed() {
    SentenceDetectorME sd = detector(true);

    assertSpans(sd, "京都です。「大阪です。」",
        new String[] {"京都です。", "「大阪です。」"}, new Span(0, 5), new Span(5, 12));
    assertSpans(sd, "「京都です。」大阪です。",
        new String[] {"「京都です。」", "大阪です。"}, new Span(0, 7), new Span(7, 12));
  }

  @ParameterizedTest
  @MethodSource("abbreviationControls")
  void abbreviationsAreNotSplit(boolean useTokenEnd, String text, String[] sentences,
      Span[] spans) {
    assertSpans(detector(useTokenEnd), text, sentences, spans);
  }

  static Stream<Arguments> abbreviationControls() {
    String latin = "Das ist z.B. gut.";
    String mixed = "Das ist z.B. gut。次です。";
    return Stream.of(true, false).flatMap(useTokenEnd -> Stream.of(
        Arguments.of(useTokenEnd, latin, new String[] {latin}, new Span[] {new Span(0, 17)}),
        Arguments.of(useTokenEnd, mixed, new String[] {"Das ist z.B. gut。", "次です。"},
            new Span[] {new Span(0, 17), new Span(17, 21)})));
  }
}
