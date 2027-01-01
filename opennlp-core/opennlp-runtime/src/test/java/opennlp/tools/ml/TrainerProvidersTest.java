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

import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import opennlp.tools.ml.maxent.GISTrainerProvider;
import opennlp.tools.ml.model.BinaryFileDataReader;
import opennlp.tools.ml.model.ModelFormat;
import opennlp.tools.ml.model.ModelFormatProvider;
import opennlp.tools.ml.perceptron.SimplePerceptronSequenceTrainer;
import opennlp.tools.util.ext.ProviderSpec;
import opennlp.tools.util.ext.Providers;

public class TrainerProvidersTest {

  @ParameterizedTest
  @EnumSource(value = AlgorithmType.class, names = "PERCEPTRON_SEQUENCE",
      mode = EnumSource.Mode.EXCLUDE)
  void testEventTrainerProviderCreatesTrainerOfType(AlgorithmType type) throws IOException {
    Assertions.assertEquals(type.getTrainerClazz(), Providers.of(EventTrainerProvider.class)
        .byName(type.getAlgorithmType()).orElseThrow()
        .create(ProviderSpec.empty()).getClass().getName());
  }

  @ParameterizedTest
  @EnumSource(value = AlgorithmType.class, names = "PERCEPTRON_SEQUENCE",
      mode = EnumSource.Mode.EXCLUDE)
  void testModelFormatProviderCreatesReaderOfType(AlgorithmType type) {
    Assertions.assertEquals(type.getReaderClazz(), Providers.of(ModelFormatProvider.class)
        .byName(type.getAlgorithmType()).orElseThrow()
        .create(ProviderSpec.empty())
        .createReader(new BinaryFileDataReader(new ByteArrayInputStream(new byte[0])))
        .getClass().getName());
  }

  @ParameterizedTest
  @EnumSource(value = AlgorithmType.class, names = "PERCEPTRON_SEQUENCE",
      mode = EnumSource.Mode.EXCLUDE)
  void testModelFormatRejectsNullArguments(AlgorithmType type) {
    final ModelFormat format = Providers.of(ModelFormatProvider.class)
        .byName(type.getAlgorithmType()).orElseThrow()
        .create(ProviderSpec.empty());
    Assertions.assertThrows(IllegalArgumentException.class, () -> format.createReader(null));
    Assertions.assertThrows(IllegalArgumentException.class,
        () -> format.createWriter(null, new DataOutputStream(OutputStream.nullOutputStream())));
  }

  @Test
  void testSequenceTrainerProviderCreatesPerceptronSequenceTrainer() throws IOException {
    Assertions.assertInstanceOf(SimplePerceptronSequenceTrainer.class,
        Providers.of(EventModelSequenceTrainerProvider.class)
            .byName(AlgorithmType.PERCEPTRON_SEQUENCE.getAlgorithmType()).orElseThrow()
            .create(ProviderSpec.empty()));
  }

  @Test
  void testRejectsUnsupportedSpec() {
    ProviderSpec spec = ProviderSpec.of(Map.of("k", "v"));
    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
        () -> new GISTrainerProvider().create(spec));
    Assertions.assertEquals("Unsupported spec: " + spec, e.getMessage());
  }
}
