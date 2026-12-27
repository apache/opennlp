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

package opennlp.shaded;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import opennlp.tools.dictionary.Dictionary;
import opennlp.tools.document.DocumentAnnotatorProvider;
import opennlp.tools.formats.WordTagSampleStreamFactory;
import opennlp.tools.ml.AlgorithmType;
import opennlp.tools.ml.EventModelSequenceTrainerProvider;
import opennlp.tools.ml.EventTrainerProvider;
import opennlp.tools.ml.libsvm.doccat.TermWeightingStrategy;
import opennlp.tools.ml.model.ModelFormatProvider;
import opennlp.tools.postag.POSModel;
import opennlp.tools.postag.POSSample;
import opennlp.tools.postag.POSTagFormat;
import opennlp.tools.postag.POSTaggerFactory;
import opennlp.tools.postag.POSTaggerME;
import opennlp.tools.stemmer.StemmerAnnotatorProvider;
import opennlp.tools.tokenize.WhitespaceTokenizer;
import opennlp.tools.util.ObjectStreamUtils;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.StringList;
import opennlp.tools.util.TrainingParameters;
import opennlp.tools.util.ext.Providers;

/**
 * Uses classes of every bundled module. {@link ShadedJarIT} runs it in a JVM that has the shaded
 * jar on its module path and only the test classes on its class path.
 */
public final class ModulePathMain {

  private static final String[] SENTENCE = {"The", "dog", "sleeps"};
  private static final String[] TAGS = {"DET", "NOUN", "VERB"};

  private ModulePathMain() {
  }

  /**
   * Runs the checks and fails with an exception if one of them does not hold.
   *
   * @param args The name of the expected module, followed by the algorithms to train with.
   * @throws IOException Thrown if a model or dictionary cannot be written or read.
   */
  public static void main(String[] args) throws IOException {
    final String module = args[0];
    for (final Class<?> type : List.of(WhitespaceTokenizer.class, Parameters.class,
        POSTaggerME.class, WordTagSampleStreamFactory.class, TermWeightingStrategy.class)) {
      require(module.equals(type.getModule().getName()),
          type + " is in " + type.getModule() + ", not in " + module);
    }
    final Providers<EventTrainerProvider> trainers = Providers.of(EventTrainerProvider.class);
    final Providers<ModelFormatProvider> formats = Providers.of(ModelFormatProvider.class);
    for (int i = 1; i < args.length; i++) {
      trainAndTag(args[i]);
      require(trainers.byName(args[i]).isPresent(), "No event trainer provider " + args[i]);
      require(formats.byName(args[i]).isPresent(), "No model format provider " + args[i]);
    }
    readDictionary();
    require(Providers.of(DocumentAnnotatorProvider.class)
        .byName(StemmerAnnotatorProvider.NAME).isPresent(), "No stemmer provider found");
    final String sequence = AlgorithmType.PERCEPTRON_SEQUENCE.getAlgorithmType();
    require(Providers.of(EventModelSequenceTrainerProvider.class).byName(sequence).isPresent(),
        "No event model sequence trainer provider " + sequence);
  }

  private static void trainAndTag(String algorithm) throws IOException {
    final TrainingParameters params = new TrainingParameters(Map.of(
        Parameters.ALGORITHM_PARAM, algorithm,
        Parameters.ITERATIONS_PARAM, 20,
        Parameters.CUTOFF_PARAM, 0));
    final POSSample[] samples = new POSSample[10];
    Arrays.fill(samples, new POSSample(SENTENCE, TAGS));
    final POSModel trained = POSTaggerME.train("eng",
        ObjectStreamUtils.createObjectStream(samples), params, new POSTaggerFactory());

    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    trained.serialize(out);
    final POSModel model = new POSModel(new ByteArrayInputStream(out.toByteArray()));
    final String[] tags = new POSTaggerME(model, POSTagFormat.CUSTOM).tag(SENTENCE);
    require(Arrays.equals(TAGS, tags), algorithm + " tagged " + Arrays.toString(tags));
  }

  private static void readDictionary() throws IOException {
    final Dictionary dictionary = new Dictionary();
    dictionary.put(new StringList(SENTENCE));
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    dictionary.serialize(out);
    require(dictionary.equals(new Dictionary(new ByteArrayInputStream(out.toByteArray()))),
        "The dictionary changed when it was written and read again");
  }

  private static void require(boolean condition, String message) {
    if (!condition) {
      throw new IllegalStateException(message);
    }
  }
}
