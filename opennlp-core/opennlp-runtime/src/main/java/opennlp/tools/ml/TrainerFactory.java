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

import java.util.Map;

import opennlp.tools.commons.Trainer;
import opennlp.tools.monitoring.DefaultTrainingProgressMonitor;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.StringUtil;
import opennlp.tools.util.TrainingConfiguration;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.ext.AmbiguousProviderException;
import opennlp.tools.util.ext.ExtensionLoader;
import opennlp.tools.util.ext.ExtensionNotLoadedException;
import opennlp.tools.util.ext.Provider;
import opennlp.tools.util.ext.Providers;

/**
 * A factory to initialize {@link Trainer} instances depending on a trainer type
 * configured via {@link Parameters}.
 * <p>
 * The {@link Parameters#ALGORITHM_PARAM} value names a provider of {@link EventTrainerProvider},
 * {@link EventModelSequenceTrainerProvider} or {@link SequenceTrainerProvider}, or the class of a
 * trainer in a package allowed by the {@link ExtensionLoader}. If no provider has an
 * {@link AlgorithmType} name and the name is not disabled, the trainer class of that type is used.
 */
public class TrainerFactory {

  public enum TrainerType {
    EVENT_MODEL_TRAINER,
    EVENT_MODEL_SEQUENCE_TRAINER,
    SEQUENCE_TRAINER
  }

  /**
   * Determines the {@link TrainerType} based on the
   * {@link Parameters#ALGORITHM_PARAM} value.
   *
   * @param trainParams - A mapping of {@link Parameters training parameters}.
   * @return The {@link TrainerType} or {@code null} if the type couldn't be determined.
   * @throws AmbiguousProviderException Thrown if several providers of that name have the highest
   *         priority.
   */
  public static TrainerType getTrainerType(Parameters trainParams) {

    String algorithmValue = trainParams.getStringParameter(Parameters.ALGORITHM_PARAM, null);

    // Check if it is defaulting to the MAXENT trainer
    if (algorithmValue == null) {
      return TrainerType.EVENT_MODEL_TRAINER;
    }

    // Providers.byName rejects a blank name, and no class has one.
    if (StringUtil.isUnicodeBlank(algorithmValue)) {
      return null;
    }
    final Providers<EventTrainerProvider> eventTrainers = Providers.of(EventTrainerProvider.class);
    if (eventTrainers.byName(algorithmValue).isPresent()) {
      return TrainerType.EVENT_MODEL_TRAINER;
    }
    final Providers<EventModelSequenceTrainerProvider> eventModelSequenceTrainers =
        Providers.of(EventModelSequenceTrainerProvider.class);
    if (eventModelSequenceTrainers.byName(algorithmValue).isPresent()) {
      return TrainerType.EVENT_MODEL_SEQUENCE_TRAINER;
    }
    final Providers<SequenceTrainerProvider> sequenceTrainers =
        Providers.of(SequenceTrainerProvider.class);
    if (sequenceTrainers.byName(algorithmValue).isPresent()) {
      return TrainerType.SEQUENCE_TRAINER;
    }

    String className = algorithmValue;
    if (!eventTrainers.isDisabled(algorithmValue)
        && !eventModelSequenceTrainers.isDisabled(algorithmValue)
        && !sequenceTrainers.isDisabled(algorithmValue)) {
      className = trainerClassName(algorithmValue);
    }
    try {
      final Class<? extends Trainer> trainerClass =
          ExtensionLoader.loadExtensionClass(Trainer.class, className);
      if (EventTrainer.class.isAssignableFrom(trainerClass)) {
        return TrainerType.EVENT_MODEL_TRAINER;
      } else if (EventModelSequenceTrainer.class.isAssignableFrom(trainerClass)) {
        return TrainerType.EVENT_MODEL_SEQUENCE_TRAINER;
      } else if (SequenceTrainer.class.isAssignableFrom(trainerClass)) {
        return TrainerType.SEQUENCE_TRAINER;
      }
    } catch (ExtensionNotLoadedException | ClassNotFoundException ignored) {
      // neither a provider name nor a trainer class
    }

    return null;
  }

  /**
   * Retrieves a {@link SequenceTrainer} that fits the given parameters.
   *
   * @param trainParams The {@link Parameters} to check for the trainer type.
   *                    Note: The entry {@link Parameters#ALGORITHM_PARAM} is used
   *                    to determine the type.
   * @param reportMap   A {@link Map} that shall be used during initialization of
   *                    the {@link SequenceTrainer}.
   * @return A valid {@link SequenceTrainer} for the configured {@code trainParams}.
   * @throws IllegalArgumentException Thrown if the trainer type could not be determined.
   * @throws ExtensionNotLoadedException Thrown if no provider of the kind has the name and the
   *         class cannot be loaded.
   */
  public static SequenceTrainer<TrainingParameters> getSequenceModelTrainer(
      TrainingParameters trainParams, Map<String, String> reportMap) {
    String trainerType = trainParams.getStringParameter(Parameters.ALGORITHM_PARAM, null);

    if (trainerType != null) {
      @SuppressWarnings("unchecked")
      final SequenceTrainer<TrainingParameters> trainer =
          instantiate(SequenceTrainerProvider.class, SequenceTrainer.class, trainerType);
      trainer.init(trainParams, reportMap);
      return trainer;
    } else {
      throw new IllegalArgumentException("Trainer type couldn't be determined!");
    }
  }

  /**
   * Retrieves an {@link EventModelSequenceTrainer} that fits the given parameters.
   *
   * @param trainParams The {@link Parameters} to check for the trainer type.
   *                    Note: The entry {@link Parameters#ALGORITHM_PARAM} is used
   *                    to determine the type.
   * @param reportMap   A {@link Map} that shall be used during initialization of
   *                    the {@link EventModelSequenceTrainer}.
   * @return A valid {@link EventModelSequenceTrainer} for the configured {@code trainParams}.
   * @throws IllegalArgumentException Thrown if the trainer type could not be determined.
   * @throws ExtensionNotLoadedException Thrown if no provider of the kind has the name and the
   *         class cannot be loaded.
   */
  public static <T> EventModelSequenceTrainer<T, TrainingParameters> getEventModelSequenceTrainer(
      TrainingParameters trainParams, Map<String, String> reportMap) {
    String trainerType = trainParams.getStringParameter(Parameters.ALGORITHM_PARAM, null);

    if (trainerType != null) {
      @SuppressWarnings("unchecked")
      final EventModelSequenceTrainer<T, TrainingParameters> trainer =
          instantiate(EventModelSequenceTrainerProvider.class, EventModelSequenceTrainer.class,
              trainerType);
      trainer.init(trainParams, reportMap);
      return trainer;
    } else {
      throw new IllegalArgumentException("Trainer type couldn't be determined!");
    }
  }

  /**
   * Works just like {@link TrainerFactory#getEventTrainer(TrainingParameters, Map, TrainingConfiguration)}
   * except that {@link TrainingConfiguration} is initialized with default values.
   */
  public static EventTrainer<TrainingParameters> getEventTrainer(
      TrainingParameters trainParams, Map<String, String> reportMap) {

    TrainingConfiguration trainingConfiguration
        = new TrainingConfiguration(new DefaultTrainingProgressMonitor(), null);
    return getEventTrainer(trainParams, reportMap, trainingConfiguration);
  }

  /**
   * Retrieves an {@link EventTrainer} that fits the given parameters.
   *
   * @param trainParams The {@link Parameters} to check for the trainer type.
   *                    Note: The entry {@link Parameters#ALGORITHM_PARAM} is used
   *                    to determine the type. If the type is not defined, the
   *                    {@link Parameters#ALGORITHM_DEFAULT_VALUE} will be used.
   * @param reportMap   A {@link Map} that shall be used during initialization of
   *                    the {@link EventTrainer}.
   * @param config      The {@link TrainingConfiguration} to be used.
   * @return A valid {@link EventTrainer} for the configured {@code trainParams}.
   * @throws ExtensionNotLoadedException Thrown if no provider of the kind has the name and the
   *         class cannot be loaded.
   */
  public static EventTrainer<TrainingParameters> getEventTrainer(
      TrainingParameters trainParams, Map<String, String> reportMap, TrainingConfiguration config) {

    // if the trainerType is not defined -- use the GISTrainer.
    String trainerType = trainParams.getStringParameter(
        Parameters.ALGORITHM_PARAM, Parameters.ALGORITHM_DEFAULT_VALUE);

    @SuppressWarnings("unchecked")
    final EventTrainer<TrainingParameters> trainer =
        instantiate(EventTrainerProvider.class, EventTrainer.class, trainerType);
    trainer.init(trainParams, reportMap, config);
    return trainer;
  }

  /**
   * @param trainParams The {@link Parameters} to validate. Must not be {@code null}.
   * @return {@code true} if the {@code trainParams} could be validated, {@code false} otherwise.
   * @throws AmbiguousProviderException Thrown if several providers of that name have the highest
   *         priority.
   */
  public static boolean isValid(Parameters trainParams) {

    // TODO: Need to validate all parameters correctly ... error prone?!
    String algorithmName = trainParams.getStringParameter(Parameters.ALGORITHM_PARAM,
        null);

    // If a trainer type can be determined, then the trainer is valid!
    if (algorithmName != null && getTrainerType(trainParams) == null) {
      return false;
    }

    try {
      // require that the Cutoff and the number of iterations be an integer.
      // if they are not set, the default values will be ok.
      trainParams.getIntParameter(Parameters.CUTOFF_PARAM,
          Parameters.CUTOFF_DEFAULT_VALUE);
      trainParams.getIntParameter(Parameters.ITERATIONS_PARAM,
          Parameters.ITERATIONS_DEFAULT_VALUE);
    } catch (NumberFormatException e) {
      return false;
    }

    // no reason to require that the dataIndexer be a 1-pass or 2-pass data indexer.
    trainParams.getStringParameter(AbstractEventTrainer.DATA_INDEXER_PARAM, null);

    // TODO: Check data indexing ...
    return true;
  }

  /**
   * Creates the trainer of {@code algorithm} through a provider of {@code spi} or by class name.
   * An {@link AlgorithmType} name that no provider has and that is not disabled denotes the
   * trainer class of that type, if that class is of the given {@code type}. The providers are
   * looked up a second time only if the first attempt fails.
   */
  private static <T, P extends Provider<? extends T>> T instantiate(Class<P> spi, Class<T> type,
                                                                    String algorithm) {
    try {
      return ExtensionLoader.instantiateExtension(spi, type, algorithm);
    } catch (ExtensionNotLoadedException e) {
      final String className = trainerClassName(algorithm);
      if (!className.equals(algorithm)) {
        final Providers<P> providers = Providers.of(spi);
        if (providers.byName(algorithm).isEmpty() && !providers.isDisabled(algorithm)
            && isOfType(type, className)) {
          return ExtensionLoader.instantiateExtension(type, className);
        }
      }
      throw e;
    }
  }

  private static boolean isOfType(Class<?> type, String className) {
    try {
      return type.isAssignableFrom(ExtensionLoader.loadExtensionClass(Trainer.class, className));
    } catch (ExtensionNotLoadedException | ClassNotFoundException e) {
      return false;
    }
  }

  /**
   * @return The trainer class name of the {@link AlgorithmType} named {@code algorithm}, or
   *         {@code algorithm} if no type has that name.
   */
  private static String trainerClassName(String algorithm) {
    for (AlgorithmType type : AlgorithmType.values()) {
      if (type.getAlgorithmType().equals(algorithm)) {
        return type.getTrainerClazz();
      }
    }
    return algorithm;
  }
}
