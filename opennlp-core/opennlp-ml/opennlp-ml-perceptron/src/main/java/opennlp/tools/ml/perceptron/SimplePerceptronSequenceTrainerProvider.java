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

import opennlp.tools.ml.AlgorithmType;
import opennlp.tools.ml.EventModelSequenceTrainer;
import opennlp.tools.ml.EventModelSequenceTrainerProvider;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.ext.ProviderSpec;

/**
 * Provides the {@link SimplePerceptronSequenceTrainer} under the name of
 * {@link AlgorithmType#PERCEPTRON_SEQUENCE}.
 *
 * @since 3.1.0
 */
public final class SimplePerceptronSequenceTrainerProvider
    implements EventModelSequenceTrainerProvider {

  @Override
  public String name() {
    return AlgorithmType.PERCEPTRON_SEQUENCE.getAlgorithmType();
  }

  @Override
  public EventModelSequenceTrainer<?, TrainingParameters> create(ProviderSpec spec) {
    if (!supports(spec)) {
      throw new IllegalArgumentException("Unsupported spec: " + spec);
    }
    return new SimplePerceptronSequenceTrainer();
  }
}
