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

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.ml.EventTrainer;
import opennlp.tools.ml.PrepAttachDataUtil;
import opennlp.tools.ml.model.Context;
import opennlp.tools.ml.model.Event;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.ObjectStreamUtils;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.TrainingParameters;

public class PerceptronTrainerTest {

  private static final String MESSAGE = "decrease must be in [0, 1)";

  private static Stream<String> validAlgorithmNames() {
    return Stream.of(PerceptronTrainer.PERCEPTRON_VALUE, PerceptronTrainer.class.getName());
  }

  @ParameterizedTest
  @MethodSource("validAlgorithmNames")
  void testValidateAcceptsAlgorithmNameAndClassName(String algorithmName) {
    TrainingParameters trainParams = new TrainingParameters();
    trainParams.put(Parameters.ALGORITHM_PARAM, algorithmName);

    PerceptronTrainer trainer = new PerceptronTrainer();
    trainer.init(trainParams, null);

    Assertions.assertDoesNotThrow(trainer::validate);
  }

  @Test
  void testValidateRejectsUnknownAlgorithm() {
    TrainingParameters trainParams = new TrainingParameters();
    trainParams.put(Parameters.ALGORITHM_PARAM, "UNKNOWN");

    PerceptronTrainer trainer = new PerceptronTrainer();
    trainer.init(trainParams, null);

    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
        trainer::validate);
    Assertions.assertEquals("algorithmName must be " + PerceptronTrainer.PERCEPTRON_VALUE
        + " or " + PerceptronTrainer.class.getName(), e.getMessage());
  }

  @ParameterizedTest
  @ValueSource(doubles = {-0.01, 1, 1.01, 6, 100, Double.NaN,
      Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
  void testSetStepSizeDecreaseRejectsValuesOutsideZeroToOneExclusive(double decrease) {
    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
        () -> new PerceptronTrainer().setStepSizeDecrease(decrease));
    Assertions.assertEquals(MESSAGE, e.getMessage());
  }

  @ParameterizedTest
  @ValueSource(doubles = {0, 0.06, 0.99})
  void testSetStepSizeDecreaseAcceptsFractions(double decrease) {
    Assertions.assertDoesNotThrow(() -> new PerceptronTrainer().setStepSizeDecrease(decrease));
  }

  @ParameterizedTest
  @ValueSource(doubles = {-0.01, 1, 6, Double.NaN,
      Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
  void testTrainingParametersRejectInvalidStepSizeDecrease(double decrease) throws IOException {
    TrainingParameters trainParams = new TrainingParameters();
    trainParams.put(Parameters.ALGORITHM_PARAM, PerceptronTrainer.PERCEPTRON_VALUE);
    trainParams.put(Parameters.CUTOFF_PARAM, 1);
    trainParams.put("StepSizeDecrease", decrease);

    EventTrainer<TrainingParameters> trainer = new PerceptronTrainer();
    trainer.init(trainParams, null);
    try (ObjectStream<Event> events = PrepAttachDataUtil.createTrainingStream()) {
      IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
          () -> trainer.train(events));
      Assertions.assertEquals(MESSAGE, e.getMessage());
    }
  }

  @Test
  void testSkippedAveragingChangesModelParameters() throws IOException {
    Context[] standard = trainWithSkippedAveraging(false);
    Context[] skipped = trainWithSkippedAveraging(true);

    Assertions.assertFalse(Arrays.equals(standard, skipped));
  }

  @Test
  void testSkippedAveragingIsDisabledByDefault() throws IOException {
    Assertions.assertArrayEquals(trainWithSkippedAveraging(false),
        trainWithSkippedAveraging(null));
  }

  private static Context[] trainWithSkippedAveraging(Boolean skipped) throws IOException {
    TrainingParameters params = new TrainingParameters();
    params.put(Parameters.ALGORITHM_PARAM, PerceptronTrainer.PERCEPTRON_VALUE);
    params.put(Parameters.CUTOFF_PARAM, 1);
    params.put(Parameters.ITERATIONS_PARAM, 30);
    params.put("Tolerance", 0.0);
    params.put("StepSizeDecrease", 0.05);
    if (skipped != null) {
      params.put("UseSkippedAveraging", skipped.booleanValue());
    }

    // Opposite labels for the same feature prevent convergence before skipping can start.
    List<Event> examples = List.of(
        new Event("a", new String[] {"shared"}),
        new Event("b", new String[] {"shared"}));
    try (ObjectStream<Event> events = ObjectStreamUtils.createObjectStream(examples)) {
      PerceptronModel model = (PerceptronModel) new PerceptronTrainer(params).train(events);
      return (Context[]) model.getDataStructures()[0];
    }
  }
}
