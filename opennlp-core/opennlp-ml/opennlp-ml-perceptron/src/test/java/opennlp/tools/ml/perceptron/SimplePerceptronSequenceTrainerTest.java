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

package opennlp.tools.ml.perceptron;

import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import opennlp.tools.util.Parameters;
import opennlp.tools.util.TrainingParameters;

public class SimplePerceptronSequenceTrainerTest {

  private static Stream<String> validAlgorithmNames() {
    return Stream.of(SimplePerceptronSequenceTrainer.PERCEPTRON_SEQUENCE_VALUE,
        SimplePerceptronSequenceTrainer.class.getName());
  }

  @ParameterizedTest
  @MethodSource("validAlgorithmNames")
  void testValidateAcceptsAlgorithmNameAndClassName(String algorithmName) {
    TrainingParameters params = new TrainingParameters();
    params.put(Parameters.ALGORITHM_PARAM, algorithmName);

    SimplePerceptronSequenceTrainer trainer = new SimplePerceptronSequenceTrainer();
    trainer.init(params, null);

    Assertions.assertDoesNotThrow(trainer::validate);
  }

  @Test
  void testValidateRejectsUnknownAlgorithm() {
    TrainingParameters params = new TrainingParameters();
    params.put(Parameters.ALGORITHM_PARAM, "UNKNOWN");

    SimplePerceptronSequenceTrainer trainer = new SimplePerceptronSequenceTrainer();
    trainer.init(params, null);

    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
        trainer::validate);
    Assertions.assertEquals("algorithmName must be "
        + SimplePerceptronSequenceTrainer.PERCEPTRON_SEQUENCE_VALUE
        + " or " + SimplePerceptronSequenceTrainer.class.getName(), e.getMessage());
  }
}
