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

package opennlp.tools.ml.maxent.io;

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

import opennlp.tools.ml.model.AbstractModel;
import opennlp.tools.util.InvalidFormatException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BinaryGISModelReaderTest {

  private static final String OUTCOME = "A";
  private static final String PREDICATE = "f";

  /**
   * Writes a binary GIS model with one outcome and one predicate.
   *
   * @param outcomePattern The outcome pattern: the context count followed by outcome indices.
   * @param parameterCount The number of parameters written after the predicate.
   * @return The model bytes.
   */
  private static byte[] model(String outcomePattern, int parameterCount) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (DataOutputStream output = new DataOutputStream(bytes)) {
      output.writeUTF("GIS");
      output.writeInt(0);
      output.writeDouble(0.0);
      output.writeInt(1);
      output.writeUTF(OUTCOME);
      output.writeInt(1);
      output.writeUTF(outcomePattern);
      output.writeInt(1);
      output.writeUTF(PREDICATE);
      for (int i = 0; i < parameterCount; i++) {
        output.writeDouble(0.0);
      }
    }
    return bytes.toByteArray();
  }

  private static BinaryGISModelReader reader(byte[] model) {
    return new BinaryGISModelReader(new DataInputStream(new ByteArrayInputStream(model)));
  }

  /**
   * @return Models whose outcome pattern count does not match their single predicate, with the
   *     expected message.
   */
  private static Stream<Arguments> invalidModels() {
    return Stream.of(
        Arguments.argumentSet("count above the predicate count", "100 0", 100,
            "Outcome pattern count exceeds remaining predicates: 100 > 1"),
        Arguments.argumentSet("negative count", "-1 0", 0,
            "Outcome pattern count is negative: -1"));
  }

  /**
   * Tests that a binary GIS model with an invalid outcome pattern count fails to load with an
   * {@link InvalidFormatException}, instead of an {@link ArrayIndexOutOfBoundsException} or a
   * model with a missing context.
   */
  @ParameterizedTest
  @MethodSource("invalidModels")
  void testRejectsInvalidOutcomePatternCount(String outcomePattern, int parameterCount,
                                             String message) throws IOException {
    BinaryGISModelReader reader = reader(model(outcomePattern, parameterCount));
    InvalidFormatException exception = assertThrows(InvalidFormatException.class,
        reader::getModel);
    assertEquals(message, exception.getMessage());
  }

  /**
   * Tests that a binary GIS model whose outcome pattern count matches its predicates loads.
   */
  @Test
  void testLoadsMatchingOutcomePatternCount() throws IOException {
    AbstractModel model = reader(model("1 0", 1)).getModel();
    assertEquals(1, model.getNumOutcomes());
    assertEquals(OUTCOME, model.getOutcome(0));
  }
}
