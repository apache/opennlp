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

package opennlp.tools.ml.model;

import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.ext.Provider;
import opennlp.tools.util.ext.ProviderSpec;

/**
 * The SPI for {@link ModelFormat} providers, named after the
 * {@link opennlp.tools.ml.AlgorithmType#getAlgorithmType() algorithm type} of the models they
 * read and write. Implementations are listed in
 * {@code META-INF/services/opennlp.tools.ml.model.ModelFormatProvider}.
 *
 * @see GenericModelReader
 * @see GenericModelWriter
 * @see opennlp.tools.util.ext.Providers
 * @since 3.1.0
 */
public interface ModelFormatProvider extends Provider<ModelFormat> {

  /**
   * {@inheritDoc} The default supports the empty spec only.
   */
  @Override
  default boolean supports(ProviderSpec spec) {
    ParamChecks.requireNonNullArg(spec, "spec");
    return ProviderSpec.empty().equals(spec);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  ModelFormat create(ProviderSpec spec);
}
