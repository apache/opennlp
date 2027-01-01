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

package opennlp.tools.ml.naivebayes;

import java.io.DataOutputStream;

import opennlp.tools.ml.AlgorithmType;
import opennlp.tools.ml.model.AbstractModel;
import opennlp.tools.ml.model.AbstractModelReader;
import opennlp.tools.ml.model.AbstractModelWriter;
import opennlp.tools.ml.model.DataReader;
import opennlp.tools.ml.model.ModelFormat;
import opennlp.tools.ml.model.ModelFormatProvider;
import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.ext.ProviderSpec;

/**
 * Provides the {@link ModelFormat} of {@link AlgorithmType#NAIVE_BAYES}, read by the
 * {@link NaiveBayesModelReader} and written by the {@link BinaryNaiveBayesModelWriter}.
 *
 * @since 3.1.0
 */
public final class NaiveBayesModelFormatProvider implements ModelFormatProvider {

  @Override
  public String name() {
    return AlgorithmType.NAIVE_BAYES.getAlgorithmType();
  }

  @Override
  public ModelFormat create(ProviderSpec spec) {
    if (!supports(spec)) {
      throw new IllegalArgumentException("Unsupported spec: " + spec);
    }
    return new ModelFormat() {
      @Override
      public AbstractModelReader createReader(DataReader dataReader) {
        ParamChecks.requireNonNullArg(dataReader, "dataReader");
        return new NaiveBayesModelReader(dataReader);
      }

      @Override
      public AbstractModelWriter createWriter(AbstractModel model, DataOutputStream out) {
        ParamChecks.requireNonNullArg(model, "model");
        ParamChecks.requireNonNullArg(out, "out");
        return new BinaryNaiveBayesModelWriter(model, out);
      }
    };
  }
}
