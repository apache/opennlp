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

package opennlp.tools.util;

import java.util.function.Function;

import opennlp.tools.commons.Internal;

/**
 * Shared upper bounds for counts read from user-supplied resources, so a crafted
 * file cannot force an outsized allocation before validation completes.
 *
 * @since 3.0.0
 */
public final class ResourceLimits {

  /**
   * System property for overriding {@link #MAX_ENTRIES}.
   * Set at JVM startup, e.g. {@code -DOPENNLP_MAX_ENTRIES=5000000}.
   * Falls back to {@code 10_000_000} if absent or invalid.
   */
  public static final String MAX_ENTRIES_PROPERTY = "OPENNLP_MAX_ENTRIES";

  /**
   * Upper bound on count fields and resource sizes that drive allocations
   * (matrix dimensions, lexicon entries, model outcome counts, and similar).
   * Configurable via {@link #MAX_ENTRIES_PROPERTY}.
   */
  public static final int MAX_ENTRIES = initLimit(MAX_ENTRIES_PROPERTY, 10_000_000);

  /**
   * System property for overriding {@link #MAX_MATRIX_CELLS}.
   * Set at JVM startup, e.g. {@code -Dopennlp.max.matrix.cells=20000000}.
   * Falls back to {@code 134_217_728} if absent or invalid.
   */
  public static final String MAX_MATRIX_CELLS_PROPERTY = "opennlp.max.matrix.cells";

  /**
   * Upper bound on the cell count of a two-dimensional cost table, whose entries
   * are far smaller than the record-sized entries {@link #MAX_ENTRIES} bounds.
   * The default of 2^27 cells caps a 16-bit cost matrix at 256 MiB, which admits
   * every published MeCab-format distribution (mecab-ko-dic 2.1.1 alone declares
   * 3822 x 2693, above {@link #MAX_ENTRIES}) while still refusing the roughly
   * 4 GiB allocation a crafted {@code 46340 46340} header would force.
   * Configurable via {@link #MAX_MATRIX_CELLS_PROPERTY}.
   */
  public static final int MAX_MATRIX_CELLS =
      initLimit(MAX_MATRIX_CELLS_PROPERTY, 134_217_728);

  /**
   * System property for overriding {@link #MAX_COMPRESSION_RATIO}.
   * Set at JVM startup, e.g. {@code -Dopennlp.max.compression.ratio=200}.
   * Falls back to {@code 100} if absent or invalid.
   */
  public static final String MAX_COMPRESSION_RATIO_PROPERTY = "opennlp.max.compression.ratio";

  /**
   * Upper bound on the ratio between the inflated and the compressed size of a model
   * package. Published models stay well below 10:1.
   * Configurable via {@link #MAX_COMPRESSION_RATIO_PROPERTY}.
   */
  public static final int MAX_COMPRESSION_RATIO = initLimit(MAX_COMPRESSION_RATIO_PROPERTY, 100);

  /**
   * System property for overriding {@link #MAX_DECOMPRESSED_BYTES}.
   * Set at JVM startup, e.g. {@code -Dopennlp.max.decompressed.bytes=4294967296}.
   * Falls back to 2 GiB if absent or invalid.
   */
  public static final String MAX_DECOMPRESSED_BYTES_PROPERTY = "opennlp.max.decompressed.bytes";

  /**
   * Upper bound on the bytes a model package may inflate to in total. Published models
   * inflate to less than 100 MiB.
   * Configurable via {@link #MAX_DECOMPRESSED_BYTES_PROPERTY}.
   */
  public static final long MAX_DECOMPRESSED_BYTES =
      initLimit(MAX_DECOMPRESSED_BYTES_PROPERTY, 2L * 1024 * 1024 * 1024);

  private ResourceLimits() {
  }

  /**
   * Reads a positive integer limit from the given system property.
   *
   * @param property The system property name. Must not be {@code null}.
   * @param defaultValue The value used when the property is absent or invalid.
   * @return The configured limit, or {@code defaultValue}.
   * @throws IllegalArgumentException Thrown if {@code property} is {@code null}.
   */
  @Internal
  public static int initLimit(String property, int defaultValue) {
    ParamChecks.requireNonNullArg(property, "property");
    final String prop = System.getProperty(property, "").trim();
    if (!prop.isEmpty()) {
      try {
        final int val = Integer.parseInt(prop);
        if (val > 0) {
          return val;
        }
      } catch (NumberFormatException ignore) {
        // Fall through to the default.
      }
    }
    return defaultValue;
  }

  /**
   * Reads a positive long limit from a system property. The value is trimmed
   * before parsing.
   *
   * @param property The system property name. Must not be {@code null}.
   * @param defaultValue The value used when the property is absent, not a number,
   *     or not positive.
   * @return The configured limit, or {@code defaultValue}.
   * @throws IllegalArgumentException Thrown if {@code property} is {@code null}.
   */
  @Internal
  public static long initLimit(String property, long defaultValue) {
    ParamChecks.requireNonNullArg(property, "property");
    final String prop = System.getProperty(property, "").trim();
    if (!prop.isEmpty()) {
      try {
        final long val = Long.parseLong(prop);
        if (val > 0) {
          return val;
        }
      } catch (NumberFormatException ignore) {
        // Use the default value.
      }
    }
    return defaultValue;
  }

  /**
   * Checks a count read from a resource against {@link #MAX_ENTRIES}.
   *
   * @param count The count to check.
   * @param label Describes the count in the error message, e.g. {@code "Outcome count"}.
   *     Must not be {@code null}.
   * @throws IllegalArgumentException Thrown if {@code label} is {@code null}, or if
   *     {@code count} is negative or exceeds {@link #MAX_ENTRIES}.
   */
  @Internal
  public static void requireWithinMaxEntries(long count, String label) {
    requireWithinMaxEntries(count, label, IllegalArgumentException::new);
  }

  /**
   * Checks a count read from a resource against {@link #MAX_ENTRIES} and reports a
   * violation through an exception of the caller's choice.
   *
   * @param <E> The type of exception thrown on a violation.
   * @param count The count to check.
   * @param label Describes the count in the error message, e.g. {@code "unigram count"}.
   *     Must not be {@code null}.
   * @param exceptionFactory Creates the exception from the error message.
   *     Must not be {@code null}.
   * @throws E Thrown if {@code count} is negative or exceeds {@link #MAX_ENTRIES}.
   * @throws IllegalArgumentException Thrown if {@code label} or {@code exceptionFactory}
   *     is {@code null}.
   */
  @Internal
  public static <E extends Exception> void requireWithinMaxEntries(long count, String label,
      Function<String, E> exceptionFactory) throws E {
    ParamChecks.requireNonNullArg(label, "label");
    ParamChecks.requireNonNullArg(exceptionFactory, "exceptionFactory");
    if (count < 0 || count > MAX_ENTRIES) {
      throw exceptionFactory.apply(label + " " + count + " exceeds safe limit of " + MAX_ENTRIES);
    }
  }
}
