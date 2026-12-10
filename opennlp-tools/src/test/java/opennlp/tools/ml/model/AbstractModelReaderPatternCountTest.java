/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.tools.ml.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import opennlp.tools.util.InvalidFormatException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AbstractModelReaderPatternCountTest {

  private static final int OUTCOME_COUNT = 2;

  private static class TestableReader extends AbstractModelReader {

    TestableReader(int predicateCount, int parameterCount) throws IOException {
      super(new BinaryFileDataReader(new DataInputStream(
          new ByteArrayInputStream(parameters(parameterCount)))));
      NUM_PREDS = predicateCount;
      NUM_OUTCOMES = OUTCOME_COUNT;
    }

    TestableReader(DataReader reader) {
      super(reader);
    }

    private static byte[] parameters(int count) throws IOException {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (DataOutputStream output = new DataOutputStream(bytes)) {
        for (int i = 0; i < count; i++) {
          output.writeDouble(i);
        }
      }
      return bytes.toByteArray();
    }

    @Override
    public void checkModelType() {}

    @Override
    public AbstractModel constructModel() { return null; }

    Context[] parameters(int[][] patterns) throws IOException {
      return getParameters(patterns);
    }

    int[][] patterns() throws IOException {
      return getOutcomePatterns();
    }

    String[] outcomes() throws IOException {
      return getOutcomes();
    }
  }

  /**
   * @return Outcome patterns for one predicate that the reader must reject, with the expected
   *     message.
   */
  private static Stream<Arguments> invalidPatterns() {
    return Stream.of(
        Arguments.argumentSet("negative count", new int[][] {{-1}},
            "Outcome pattern count is negative: -1"),
        Arguments.argumentSet("count above the predicate count", new int[][] {{2}},
            "Outcome pattern count exceeds remaining predicates: 2 > 1"),
        Arguments.argumentSet("maximum int count", new int[][] {{Integer.MAX_VALUE}},
            "Outcome pattern count exceeds remaining predicates: 2147483647 > 1"),
        Arguments.argumentSet("second pattern above the remaining predicates",
            new int[][] {{1}, {1}},
            "Outcome pattern count exceeds remaining predicates: 1 > 0"),
        Arguments.argumentSet("counts below the predicate count", new int[][] {{0}},
            "Outcome pattern counts do not match predicate count: 0 != 1"),
        Arguments.argumentSet("empty pattern", new int[][] {{}},
            "Outcome pattern is empty"),
        Arguments.argumentSet("outcome index equal to the outcome count",
            new int[][] {{1, OUTCOME_COUNT}},
            "Outcome pattern index out of range: " + OUTCOME_COUNT + " not in [0, "
                + OUTCOME_COUNT + ")"),
        Arguments.argumentSet("outcome index above the outcome count", new int[][] {{1, 0, 99}},
            "Outcome pattern index out of range: 99 not in [0, " + OUTCOME_COUNT + ")"),
        Arguments.argumentSet("negative outcome index", new int[][] {{1, -1}},
            "Outcome pattern index out of range: -1 not in [0, " + OUTCOME_COUNT + ")"));
  }

  /**
   * Tests that invalid outcome pattern counts are rejected with an
   * {@link InvalidFormatException} instead of a runtime exception or a missing context.
   */
  @ParameterizedTest
  @MethodSource("invalidPatterns")
  void testRejectsInvalidPatternCounts(int[][] patterns, String message) throws IOException {
    TestableReader reader = new TestableReader(1, 0);
    InvalidFormatException exception = assertThrows(InvalidFormatException.class,
        () -> reader.parameters(patterns));
    assertEquals(message, exception.getMessage());
  }

  /**
   * @return Valid outcome patterns with the predicate count, the number of parameters they
   *     read, and the outcomes expected for each predicate.
   */
  private static Stream<Arguments> validPatterns() {
    return Stream.of(
        Arguments.argumentSet("one predicate without outcomes", new int[][] {{1}}, 1, 0,
            new int[][] {{}}),
        Arguments.argumentSet("zero count before a matching count", new int[][] {{0}, {1}}, 1, 0,
            new int[][] {{}}),
        Arguments.argumentSet("zero count in between", new int[][] {{1, 0}, {0, 1}, {1, 1}}, 2, 2,
            new int[][] {{0}, {1}}),
        Arguments.argumentSet("several predicates per pattern",
            new int[][] {{2, 0}, {1, 0, 1}}, 3, 4,
            new int[][] {{0}, {0}, {0, 1}}));
  }

  /**
   * Tests that outcome patterns whose counts add up to the predicate count give one context per
   * predicate, with the outcomes of its pattern.
   */
  @ParameterizedTest
  @MethodSource("validPatterns")
  void testAcceptsMatchingPatternCounts(int[][] patterns, int predicateCount, int parameterCount,
                                        int[][] outcomes) throws IOException {
    Context[] contexts = new TestableReader(predicateCount, parameterCount).parameters(patterns);

    assertEquals(outcomes.length, contexts.length);
    for (int i = 0; i < contexts.length; i++) {
      assertArrayEquals(outcomes[i], contexts[i].getOutcomes());
    }
  }

  /**
   * Tests that a non-numeric value in an outcome pattern is rejected with an
   * {@link InvalidFormatException}.
   */
  @Test
  void testRejectsNonNumericPatternCount() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DataOutputStream output = new DataOutputStream(bytes)) {
      output.writeInt(1);
      output.writeUTF("invalid 0");
    }
    TestableReader reader = new TestableReader(new BinaryFileDataReader(
        new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    InvalidFormatException exception = assertThrows(InvalidFormatException.class, reader::patterns);
    assertEquals("Invalid outcome pattern value: invalid", exception.getMessage());
  }

  /**
   * Tests that an outcome index read from the model is checked against the number of outcomes
   * read by {@link AbstractModelReader#getOutcomes()}.
   */
  @Test
  void testRejectsOutcomeIndexAboveReadOutcomeCount() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DataOutputStream output = new DataOutputStream(bytes)) {
      output.writeInt(1);
      output.writeUTF("outcome");
      output.writeInt(1);
      output.writeUTF("1 99");
      output.writeDouble(0);
    }
    TestableReader reader = new TestableReader(new BinaryFileDataReader(
        new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    reader.outcomes();
    int[][] patterns = reader.patterns();
    reader.NUM_PREDS = 1;
    InvalidFormatException exception = assertThrows(InvalidFormatException.class,
        () -> reader.parameters(patterns));
    assertEquals("Outcome pattern index out of range: 99 not in [0, 1)", exception.getMessage());
  }

  /**
   * Tests that outcome indices are not checked if {@link AbstractModelReader#getOutcomes()} has
   * not been called, so readers that read outcomes their own way keep working.
   */
  @Test
  void testSkipsOutcomeIndexCheckWithoutReadOutcomes() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DataOutputStream output = new DataOutputStream(bytes)) {
      output.writeInt(1);
      output.writeUTF("1 99");
      output.writeDouble(0);
    }
    TestableReader reader = new TestableReader(new BinaryFileDataReader(
        new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    int[][] patterns = reader.patterns();
    reader.NUM_PREDS = 1;
    Context[] contexts = reader.parameters(patterns);

    assertEquals(1, contexts.length);
    assertArrayEquals(new int[] {99}, contexts[0].getOutcomes());
  }
}
