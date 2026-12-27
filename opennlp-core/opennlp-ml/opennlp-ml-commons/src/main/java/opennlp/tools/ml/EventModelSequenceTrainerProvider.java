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

import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.ext.Provider;
import opennlp.tools.util.ext.ProviderSpec;

/**
 * The SPI for {@link EventModelSequenceTrainer} providers, named after the
 * {@link opennlp.tools.util.Parameters#ALGORITHM_PARAM} value they train, see
 * {@link AlgorithmType}. Implementations are listed in
 * {@code META-INF/services/opennlp.tools.ml.EventModelSequenceTrainerProvider}.
 *
 * @see opennlp.tools.util.ext.Providers
 * @since 3.1.0
 */
public interface EventModelSequenceTrainerProvider
    extends Provider<EventModelSequenceTrainer<?, TrainingParameters>> {

  /**
   * {@inheritDoc} The default supports the empty spec only, since training parameters are passed
   * to the trainer when it is initialized.
   */
  @Override
  default boolean supports(ProviderSpec spec) {
    ParamChecks.requireNonNullArg(spec, "spec");
    return ProviderSpec.empty().equals(spec);
  }
}
