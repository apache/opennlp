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

package opennlp.tools.ml;

import java.io.IOException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.ml.TrainerFactory.TrainerType;
import opennlp.tools.ml.model.Event;
import opennlp.tools.ml.perceptron.SimplePerceptronSequenceTrainer;
import opennlp.tools.monitoring.DefaultTrainingProgressMonitor;
import opennlp.tools.monitoring.StopCriteria;
import opennlp.tools.util.ObjectStreamUtils;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.TrainingConfiguration;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.ext.ExtensionNotLoadedException;
import opennlp.tools.util.ext.Providers;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

public class TrainerFactoryTest {

  private static final String EVENT_TRAINER_KEY =
      Providers.CONFIGURATION_KEY_PREFIX + EventTrainerProvider.class.getName();
  private static final String EVENT_TRAINER_DISABLED_KEY =
      EVENT_TRAINER_KEY + Providers.DISABLED_KEY_SUFFIX;
  private static final String EVENT_TRAINER_ALLOWED_KEY =
      EVENT_TRAINER_KEY + Providers.ALLOWED_KEY_SUFFIX;
  private static final String SEQUENCE_TRAINER_ALLOWED_KEY = Providers.CONFIGURATION_KEY_PREFIX
      + EventModelSequenceTrainerProvider.class.getName() + Providers.ALLOWED_KEY_SUFFIX;
  private static final String NONE = ",";

  private TrainingParameters mlParams;

  @BeforeEach
  void setup() {
    mlParams = new TrainingParameters();
    mlParams.put(Parameters.ALGORITHM_PARAM, Parameters.ALGORITHM_DEFAULT_VALUE);
    mlParams.put(Parameters.ITERATIONS_PARAM, 10);
    mlParams.put(Parameters.CUTOFF_PARAM, 5);
  }

  @AfterEach
  void clearConfiguration() {
    System.clearProperty(EVENT_TRAINER_DISABLED_KEY);
    System.clearProperty(EVENT_TRAINER_ALLOWED_KEY);
    System.clearProperty(SEQUENCE_TRAINER_ALLOWED_KEY);
  }

  @ParameterizedTest
  @CsvSource({
      "MAXENT, EVENT_MODEL_TRAINER",
      "MAXENT_QN, EVENT_MODEL_TRAINER",
      "PERCEPTRON, EVENT_MODEL_TRAINER",
      "NAIVEBAYES, EVENT_MODEL_TRAINER",
      "PERCEPTRON_SEQUENCE, EVENT_MODEL_SEQUENCE_TRAINER",
      "opennlp.tools.ml.maxent.GISTrainer, EVENT_MODEL_TRAINER",
      "opennlp.tools.ml.MockEventTrainer, EVENT_MODEL_TRAINER",
      "opennlp.tools.ml.MockSequenceTrainer, EVENT_MODEL_SEQUENCE_TRAINER",
      "MOCK_EVENT, EVENT_MODEL_TRAINER",
      "MOCK_SEQUENCE, SEQUENCE_TRAINER"
  })
  void testTrainerType(String algorithm, TrainerType expected) {
    mlParams.put(Parameters.ALGORITHM_PARAM, algorithm);
    Assertions.assertEquals(expected, TrainerFactory.getTrainerType(mlParams));
    Assertions.assertTrue(TrainerFactory.isValid(mlParams));
  }

  @ParameterizedTest
  @ValueSource(strings = {"xyz", "", " ", "\u00A0", "maxent"})
  void testUnknownTrainer(String algorithm) {
    mlParams.put(Parameters.ALGORITHM_PARAM, algorithm);
    Assertions.assertNull(TrainerFactory.getTrainerType(mlParams));
    Assertions.assertFalse(TrainerFactory.isValid(mlParams));
  }

  @Test
  void testThirdPartyProviderCreatesTrainer() {
    mlParams.put(Parameters.ALGORITHM_PARAM, MockEventTrainerProvider.NAME);
    assertInstanceOf(MockEventTrainer.class, TrainerFactory.getEventTrainer(mlParams, null));

    mlParams.put(Parameters.ALGORITHM_PARAM, MockSequenceTrainerProvider.NAME);
    assertInstanceOf(MockSequenceClassificationTrainer.class,
        TrainerFactory.getSequenceModelTrainer(mlParams, null));
  }

  @ParameterizedTest
  @CsvSource({
      "MAXENT, opennlp.tools.ml.maxent.GISTrainer",
      "MAXENT_QN, opennlp.tools.ml.maxent.quasinewton.QNTrainer",
      "PERCEPTRON, opennlp.tools.ml.perceptron.PerceptronTrainer",
      "NAIVEBAYES, opennlp.tools.ml.naivebayes.NaiveBayesTrainer"
  })
  void testBuiltInEventTrainerWithoutProvider(String algorithm, String trainerClass)
      throws IOException {
    System.setProperty(EVENT_TRAINER_ALLOWED_KEY, NONE);
    mlParams.put(Parameters.ALGORITHM_PARAM, algorithm);
    mlParams.put(Parameters.CUTOFF_PARAM, 0);

    Assertions.assertEquals(TrainerType.EVENT_MODEL_TRAINER, TrainerFactory.getTrainerType(mlParams));
    EventTrainer<TrainingParameters> trainer = TrainerFactory.getEventTrainer(mlParams, null);
    Assertions.assertEquals(trainerClass, trainer.getClass().getName());
    Assertions.assertNotNull(trainer.train(ObjectStreamUtils.createObjectStream(
        new Event("yes", new String[] {"f=a"}), new Event("no", new String[] {"f=b"}))));
  }

  @Test
  void testBuiltInSequenceTrainerWithoutProvider() {
    System.setProperty(SEQUENCE_TRAINER_ALLOWED_KEY, NONE);
    mlParams.put(Parameters.ALGORITHM_PARAM, AlgorithmType.PERCEPTRON_SEQUENCE.getAlgorithmType());

    Assertions.assertEquals(TrainerType.EVENT_MODEL_SEQUENCE_TRAINER,
        TrainerFactory.getTrainerType(mlParams));
    assertInstanceOf(SimplePerceptronSequenceTrainer.class,
        TrainerFactory.getEventModelSequenceTrainer(mlParams, null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", NONE})
  void testDisabledBuiltInIsNotResolved(String allowed) {
    System.setProperty(EVENT_TRAINER_DISABLED_KEY, Parameters.ALGORITHM_DEFAULT_VALUE);
    System.setProperty(EVENT_TRAINER_ALLOWED_KEY, allowed);

    Assertions.assertNull(TrainerFactory.getTrainerType(mlParams));
    ExtensionNotLoadedException e = Assertions.assertThrows(ExtensionNotLoadedException.class,
        () -> TrainerFactory.getEventTrainer(mlParams, null));
    Assertions.assertTrue(e.getMessage().startsWith("No opennlp.tools.ml.EventTrainerProvider "
        + "provider is named 'MAXENT'. Class 'MAXENT' is not in an allowed package."),
        e.getMessage());
  }

  @Test
  void testEventTrainerRejectsSequenceAlgorithm() {
    mlParams.put(Parameters.ALGORITHM_PARAM, AlgorithmType.PERCEPTRON_SEQUENCE.getAlgorithmType());
    ExtensionNotLoadedException e = Assertions.assertThrows(ExtensionNotLoadedException.class,
        () -> TrainerFactory.getEventTrainer(mlParams, null));
    Assertions.assertTrue(e.getMessage().startsWith("No opennlp.tools.ml.EventTrainerProvider "
        + "provider is named 'PERCEPTRON_SEQUENCE'. Class 'PERCEPTRON_SEQUENCE' is not in an "
        + "allowed package."), e.getMessage());
  }

  @Test
  void testGetEventTrainerConfiguration() {
    mlParams.put(Parameters.ALGORITHM_PARAM, Parameters.ALGORITHM_DEFAULT_VALUE);

    TrainingConfiguration config = new TrainingConfiguration(new DefaultTrainingProgressMonitor(),
        new MockStopCriteria());

    AbstractTrainer<TrainingParameters> trainer =
            (AbstractTrainer<TrainingParameters>) TrainerFactory.getEventTrainer(mlParams, null, config);
    TrainingConfiguration configuration = trainer.getTrainingConfiguration();
    assertAll(
            () -> assertInstanceOf(DefaultTrainingProgressMonitor.class, configuration.progMon()),
            () -> assertInstanceOf(MockStopCriteria.class, configuration.stopCriteria()));
  }

  private static class MockStopCriteria implements StopCriteria<Double> {
    @Override
    public String getMessageIfSatisfied() {
      return "";
    }

    @Override
    public boolean test(Double aDouble) {
      return false;
    }
  }
}
