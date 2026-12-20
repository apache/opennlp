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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.dictionary.Dictionary;
import opennlp.tools.ml.model.MaxentModel;
import opennlp.tools.util.Span;
import opennlp.tools.util.StringList;

/**
 * Tests sentence breaks in unspaced text, such as Japanese, with a controlled model
 * that always selects {@link SentenceDetectorME#SPLIT}.
 */
public class SentenceDetectorMEUnspacedTextTest {

  private static final MaxentModel ALWAYS_SPLIT = new MaxentModel() {
    @Override
    public double[] eval(String[] context) {
      return eval(context, new double[2]);
    }

    @Override
    public double[] eval(String[] context, double[] probs) {
      probs[0] = 1d;
      probs[1] = 0d;
      return probs;
    }

    @Override
    public double[] eval(String[] context, float[] values) {
      return eval(context);
    }

    @Override
    public String getBestOutcome(double[] outcomes) {
      return SentenceDetectorME.SPLIT;
    }

    @Override
    public String getAllOutcomes(double[] outcomes) {
      return "";
    }

    @Override
    public String getOutcome(int i) {
      return i == 0 ? SentenceDetectorME.SPLIT : SentenceDetectorME.NO_SPLIT;
    }

    @Override
    public int getIndex(String outcome) {
      if (SentenceDetectorME.SPLIT.equals(outcome)) {
        return 0;
      }
      return SentenceDetectorME.NO_SPLIT.equals(outcome) ? 1 : -1;
    }

    @Override
    public int getNumOutcomes() {
      return 2;
    }
  };

  private static SentenceDetectorME detector(String language, boolean useTokenEnd,
      char[] eos, Dictionary abbreviations) {
    SentenceDetectorFactory factory =
        new SentenceDetectorFactory(language, useTokenEnd, abbreviations, eos);
    SentenceModel model = new SentenceModel(language, ALWAYS_SPLIT,
        Collections.emptyMap(), factory);
    return new SentenceDetectorME(model);
  }

  private static void assertSpans(SentenceDetectorME detector, String text,
      Span... expected) {
    Span[] actual = detector.sentPosDetect(text);
    Assertions.assertEquals(expected.length, actual.length, text);
    for (int i = 0; i < expected.length; i++) {
      Assertions.assertEquals(expected[i].getStart(), actual[i].getStart(), text);
      Assertions.assertEquals(expected[i].getEnd(), actual[i].getEnd(), text);
    }
    Assertions.assertEquals(expected.length, detector.probs().length, text);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testJapaneseWithoutAndWithSpace(boolean useTokenEnd) {
    char[] eos = {'。'};
    SentenceDetectorME detector = detector("jpn", useTokenEnd, eos, null);

    String unspaced = "京都です。大阪です。";
    Assertions.assertArrayEquals(new String[] {"京都です。", "大阪です。"},
        detector.sentDetect(unspaced));
    assertSpans(detector, unspaced, new Span(0, 5), new Span(5, 10));

    String spaced = "京都です。 大阪です。";
    Assertions.assertArrayEquals(new String[] {"京都です。", "大阪です。"},
        detector.sentDetect(spaced));
    assertSpans(detector, spaced, new Span(0, 5), new Span(6, 11));
  }

  @Test
  void testQuotedJapaneseKeepsClosingPunctuationWithFirstSentence() {
    SentenceDetectorME detector = detector("jpn", true, new char[] {'。'}, null);
    String text = "「京都です。」大阪です。";

    Assertions.assertArrayEquals(new String[] {"「京都です。」", "大阪です。"},
        detector.sentDetect(text));
    assertSpans(detector, text, new Span(0, 7), new Span(7, 12));
  }

  @Test
  void testAbbreviationStillBlocksBreak() {
    Dictionary abbreviations = new Dictionary();
    abbreviations.put(new StringList("z.B."));
    SentenceDetectorME detector = detector("deu", false, new char[] {'.'}, abbreviations);
    String text = "Das ist z.B. gut.";

    Assertions.assertArrayEquals(new String[] {text}, detector.sentDetect(text));
    assertSpans(detector, text, new Span(0, text.length()));
  }
}
