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

package opennlp.tools.ml.maxent.quasinewton;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.ml.PrepAttachDataUtil;
import opennlp.tools.ml.model.DataIndexer;
import opennlp.tools.ml.model.Event;
import opennlp.tools.ml.model.OnePassRealValueDataIndexer;
import opennlp.tools.ml.model.RealValueFileEventStream;
import opennlp.tools.ml.model.TwoPassDataIndexer;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.ObjectStreamUtils;
import opennlp.tools.util.Parameters;
import opennlp.tools.util.TrainingParameters;

/**
 * Checks that {@link ParallelNegLogLikelihood} computes the same value and gradient as
 * {@link NegLogLikelihood}, independent of the number of threads.
 */
public class ParallelNegLogLikelihoodTest {

  private static final String REAL_VALUED_DATA =
      "src/test/resources/data/opennlp/maxent/real-valued-weights-training-data.txt";

  // Index of the preposition in the context of a prepositional attachment event.
  private static final int PREP_INDEX = 2;

  // Allowed difference of a gradient entry when partial gradients are summed.
  private static final double GRADIENT_ROUNDING_DELTA = 1e-9;

  // Two outcomes, real valued features, fewer contexts than the largest thread count.
  private static DataIndexer<TrainingParameters> realValuedIndexer;

  // The prepositions of the prepositional attachment data as outcomes: 74 outcomes.
  private static DataIndexer<TrainingParameters> prepositionIndexer;

  @BeforeAll
  static void initIndexers() throws IOException {
    TrainingParameters indexingParameters = new TrainingParameters();
    indexingParameters.put(Parameters.CUTOFF_PARAM, 1);

    realValuedIndexer = new OnePassRealValueDataIndexer();
    realValuedIndexer.init(indexingParameters, new HashMap<>());
    realValuedIndexer.index(new RealValueFileEventStream(REAL_VALUED_DATA,
        StandardCharsets.UTF_8.name()));

    List<Event> events = new ArrayList<>();
    try (ObjectStream<Event> ppa = PrepAttachDataUtil.createTrainingStream()) {
      Event event;
      while ((event = ppa.read()) != null) {
        String[] context = event.getContext();
        List<String> features = new ArrayList<>(List.of(context));
        features.remove(PREP_INDEX);
        events.add(new Event(context[PREP_INDEX], features.toArray(new String[0])));
      }
    }
    prepositionIndexer = new TwoPassDataIndexer();
    prepositionIndexer.init(indexingParameters, new HashMap<>());
    prepositionIndexer.index(ObjectStreamUtils.createObjectStream(events));
  }

  /*
   * With at most half as many outcomes as threads, the gradient sums partial gradients
   * of several context ranges and may differ from the single-threaded one by rounding.
   */
  static Stream<Arguments> indexersAndThreads() {
    return Stream.of(
        Arguments.of("real valued", realValuedIndexer, 2, 0d),
        Arguments.of("real valued", realValuedIndexer, 3, 0d),
        Arguments.of("real valued", realValuedIndexer, 7, GRADIENT_ROUNDING_DELTA),
        Arguments.of("real valued", realValuedIndexer, 100, GRADIENT_ROUNDING_DELTA),
        Arguments.of("prepositions", prepositionIndexer, 2, 0d),
        Arguments.of("prepositions", prepositionIndexer, 3, 0d),
        Arguments.of("prepositions", prepositionIndexer, 7, 0d),
        Arguments.of("prepositions", prepositionIndexer, 100, 0d),
        Arguments.of("prepositions", prepositionIndexer, 200, GRADIENT_ROUNDING_DELTA));
  }

  @ParameterizedTest(name = "{0}, {2} threads")
  @MethodSource("indexersAndThreads")
  void testSameValueAndGradientAsSingleThreaded(String data,
      DataIndexer<TrainingParameters> indexer, int threads, double gradientDelta) {
    NegLogLikelihood expected = new NegLogLikelihood(indexer);
    ParallelNegLogLikelihood actual = new ParallelNegLogLikelihood(indexer, threads);

    // Two different points in sequence on the same instance.
    for (double scale : new double[] {0.1, -0.3}) {
      double[] x = pointAt(actual.getDimension(), scale);

      Assertions.assertEquals(expected.valueAt(x), actual.valueAt(x), 0d);
      Assertions.assertArrayEquals(expected.gradientAt(x), actual.gradientAt(x),
          gradientDelta);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1})
  void testRejectsInvalidThreads(int threads) {
    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
        () -> new ParallelNegLogLikelihood(realValuedIndexer, threads));
    Assertions.assertEquals("threads must be positive", e.getMessage());
  }

  // A deterministic point with varying positive and negative coordinates.
  private static double[] pointAt(int dimension, double scale) {
    double[] x = new double[dimension];
    for (int i = 0; i < dimension; i++) {
      x[i] = scale * ((i * 7919) % 13 - 6);
    }
    return x;
  }
}
