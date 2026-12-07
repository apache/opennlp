/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.dl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class InferenceOptionsValidationTest {

  @Test
  void testValidSplitOptions() {
    final InferenceOptions options = new InferenceOptions();
    options.setDocumentSplitSize(2);
    options.setSplitOverlapSize(1);

    assertDoesNotThrow(() -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testRejectsZeroDocumentSplitSize() {
    final InferenceOptions options = new InferenceOptions();
    options.setDocumentSplitSize(0);

    assertThrows(IllegalArgumentException.class, () -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testRejectsNegativeDocumentSplitSize() {
    final InferenceOptions options = new InferenceOptions();
    options.setDocumentSplitSize(-1);

    assertThrows(IllegalArgumentException.class, () -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testRejectsNegativeSplitOverlapSize() {
    final InferenceOptions options = new InferenceOptions();
    options.setSplitOverlapSize(-1);

    assertThrows(IllegalArgumentException.class, () -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testRejectsSplitOverlapSizeEqualToDocumentSplitSize() {
    final InferenceOptions options = new InferenceOptions();
    options.setDocumentSplitSize(2);
    options.setSplitOverlapSize(2);

    assertThrows(IllegalArgumentException.class, () -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testRejectsSplitOverlapSizeGreaterThanDocumentSplitSize() {
    final InferenceOptions options = new InferenceOptions();
    options.setDocumentSplitSize(2);
    options.setSplitOverlapSize(3);

    assertThrows(IllegalArgumentException.class, () -> AbstractDL.validateSplitOptions(options));
  }

  @Test
  void testInferenceSettingsCopyTheOptionsOnce() {
    final InferenceOptions options = new InferenceOptions();
    options.setIncludeAttentionMask(false);
    options.setIncludeTokenTypeIds(false);
    options.setDocumentSplitSize(7);
    options.setSplitOverlapSize(3);
    options.setNormalizeWhitespace(true);
    options.setNormalizeDashes(true);

    final AbstractDL.InferenceSettings settings = AbstractDL.InferenceSettings.from(options);
    options.setDocumentSplitSize(9);

    assertEquals(new AbstractDL.InferenceSettings(false, false, 7, 3, true, true), settings);
  }

  @Test
  void testInferenceSettingsRejectNullOptions() {
    assertThrows(IllegalArgumentException.class, () -> AbstractDL.InferenceSettings.from(null));
  }

  /** Checks that the setter rejects a negative thread count and keeps the previous value. */
  @ParameterizedTest
  @ValueSource(ints = {-1, Integer.MIN_VALUE})
  void testNegativeIntraOpNumThreadsIsRejected(int threads) {
    final InferenceOptions options = new InferenceOptions();
    final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
        () -> options.setIntraOpNumThreads(threads));
    assertEquals("intraOpNumThreads must not be negative", e.getMessage());
    assertEquals(0, options.getIntraOpNumThreads());
  }

  /** Checks that the setter rejects a negative limit and keeps the previous value. */
  @ParameterizedTest
  @ValueSource(ints = {-1, Integer.MIN_VALUE})
  void testNegativeMaxConcurrentInferencesIsRejected(int limit) {
    final InferenceOptions options = new InferenceOptions();
    final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
        () -> options.setMaxConcurrentInferences(limit));
    assertEquals("maxConcurrentInferences must not be negative", e.getMessage());
    assertEquals(0, options.getMaxConcurrentInferences());
  }
}
