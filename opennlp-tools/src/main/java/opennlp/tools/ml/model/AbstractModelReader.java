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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.StringTokenizer;
import java.util.zip.GZIPInputStream;

import opennlp.tools.util.InvalidFormatException;

/**
 * An abstract, basic implementation of a model reader.
 */
public abstract class AbstractModelReader {

  /**
   * System property for overriding the maximum number of entries (outcomes, predicates,
   * outcome patterns, chunk counts) that may be read from a model file or training data.
   * Set at JVM startup, e.g. {@code -DOPENNLP_MAX_ENTRIES=5000000}.
   * Falls back to {@code 10_000_000} if absent or invalid.
   */
  public static final String MAX_ENTRIES_PROPERTY = "OPENNLP_MAX_ENTRIES";

  /**
   * Upper bound on count fields read from a model file.
   * Prevents OOM on crafted inputs with oversized array size declarations.
   * Configurable via the {@link #MAX_ENTRIES_PROPERTY} system property.
   */
  static final int MAX_ENTRIES = initMaxEntries();

  private static int initMaxEntries() {
    String prop = System.getProperty(MAX_ENTRIES_PROPERTY, "").trim();
    if (!prop.isEmpty()) {
      try {
        int val = Integer.parseInt(prop);
        if (val > 0) return val;
      } catch (NumberFormatException ignore) { }
    }
    return 10_000_000;
  }

  /**
   * The number of predicates contained in a model.
   */
  protected int NUM_PREDS;
  /**
   * The number of outcomes contained in a model, as read by {@link #getOutcomes()};
   * {@code -1} until {@link #getOutcomes()} is called.
   */
  protected int NUM_OUTCOMES = -1;
  protected DataReader dataReader;

  /**
   * Initializes a {@link AbstractModelReader} via a {@link File}.
   *
   * @param f The {@link File} that references the model to be read.
   *
   * @throws IOException Thrown if IO errors occurred.
   */
  public AbstractModelReader(File f) throws IOException {
    String filename = f.getName();
    InputStream input;
    // handle the zipped/not zipped distinction
    if (filename.endsWith(".gz")) {
      input = new GZIPInputStream(new FileInputStream(f));
      filename = filename.substring(0,filename.length() - 3);
    }
    else {
      input = new FileInputStream(f);
    }

    // handle the different formats
    if (filename.endsWith(".bin")) {
      this.dataReader = new BinaryFileDataReader(input);
    }
    else {  // filename ends with ".txt"
      this.dataReader = new PlainTextFileDataReader(input);
    }
  }

  /**
   * Initializes a {@link AbstractModelReader} via a {@link DataReader}.
   *
   * @param dataReader The {@link DataReader} that references the model to be read.
   */
  public AbstractModelReader(DataReader dataReader) {
    super();
    this.dataReader = dataReader;
  }

  /**
   * Implement as needed for the format the model is stored in.
   *
   * @return Reads in an {@code int} value from the underlying {@link DataReader}.
   */
  public int readInt() throws IOException {
    return dataReader.readInt();
  }

  /**
   * Implement as needed for the format the model is stored in.
   *
   * @return Reads in a {@code double} value from the underlying {@link DataReader}.
   */
  public double readDouble() throws IOException {
    return dataReader.readDouble();
  }

  /**
   * Implement as needed for the format the model is stored in.
   *
   * @return Reads in an {@code UTF-encoded String}
   *         value from the underlying {@link DataReader}.
   */
  public String readUTF() throws IOException {
    return dataReader.readUTF();
  }

  /**
   * @return Retrieves the read {@link AbstractModel} instance.
   * @throws IOException Thrown if IO errors occurred constructing the model.
   */
  public AbstractModel getModel() throws IOException {
    checkModelType();
    return constructModel();
  }

  /**
   * Checks the model type via the the underlying {@link DataReader}.
   * 
   * @throws IOException Thrown if IO errors occurred checking the model type.
   */
  public abstract void checkModelType() throws IOException;

  /**
   * Constructs a {@link AbstractModel model}.
   *
   * @return A {@link AbstractModel} reconstructed from a model's (read) attributes.
   * @throws IOException Thrown if IO errors occurred during (re-)construction.
   */
  public abstract AbstractModel constructModel() throws IOException;

  /**
   * @return Reads and retrieves the {@code outcome labels} from the model.
   * @throws IOException Thrown if IO errors occurred.
   * @throws IllegalArgumentException Thrown if the outcome count is negative or
   *     exceeds {@link #MAX_ENTRIES}.
   */
  protected String[] getOutcomes() throws IOException {
    NUM_OUTCOMES = readInt();
    if (NUM_OUTCOMES < 0 || NUM_OUTCOMES > MAX_ENTRIES) {
      throw new IllegalArgumentException(
          "Outcome count " + NUM_OUTCOMES + " exceeds safe limit of " + MAX_ENTRIES);
    }
    String[] outcomeLabels = new String[NUM_OUTCOMES];
    for (int i = 0; i < NUM_OUTCOMES; i++) outcomeLabels[i] = readUTF();
    return outcomeLabels;
  }

  /**
   * @return Reads and retrieves the {@code outcome patterns} from the model.
   * @throws IOException Thrown if IO errors occurred.
   * @throws InvalidFormatException Thrown if an outcome pattern contains a non-numeric value.
   * @throws IllegalArgumentException Thrown if the outcome pattern count is negative or
   *     exceeds {@link #MAX_ENTRIES}.
   */
  protected int[][] getOutcomePatterns() throws IOException {
    int numOCTypes = readInt();
    if (numOCTypes < 0 || numOCTypes > MAX_ENTRIES) {
      throw new IllegalArgumentException(
          "Outcome pattern count " + numOCTypes + " exceeds safe limit of " + MAX_ENTRIES);
    }
    int[][] outcomePatterns = new int[numOCTypes][];
    for (int i = 0; i < numOCTypes; i++) {
      StringTokenizer tok = new StringTokenizer(readUTF(), " ");
      int[] infoInts = new int[tok.countTokens()];
      for (int j = 0; tok.hasMoreTokens(); j++) {
        String value = tok.nextToken();
        try {
          infoInts[j] = Integer.parseInt(value);
        } catch (NumberFormatException e) {
          throw new InvalidFormatException("Invalid outcome pattern value: " + value, e);
        }
      }
      outcomePatterns[i] = infoInts;
    }
    return outcomePatterns;
  }

  /**
   * @return Reads and retrieves the {@code predicates} from the model.
   * @throws IOException Thrown if IO errors occurred.
   * @throws IllegalArgumentException Thrown if the predicate count is negative or
   *     exceeds {@link #MAX_ENTRIES}.
   */
  protected String[] getPredicates() throws IOException {
    NUM_PREDS = readInt();
    if (NUM_PREDS < 0 || NUM_PREDS > MAX_ENTRIES) {
      throw new IllegalArgumentException(
          "Predicate count " + NUM_PREDS + " exceeds safe limit of " + MAX_ENTRIES);
    }
    String[] predLabels = new String[NUM_PREDS];
    for (int i = 0; i < NUM_PREDS; i++)
        predLabels[i] = readUTF();
    return predLabels;
  }

  /**
   * Reads the parameters from a file and populates an array of {@link Context} objects.
   * <p>
   * Outcome indices are checked against the number of outcomes read by {@link #getOutcomes()},
   * and only if {@link #getOutcomes()} has been called before this method.
   * 
   * @param outcomePatterns The outcome patterns for the model. The first index refers to which
   *     outcome pattern (a set of outcomes that occurs with a context) is being specified. The
   *     second index specifies the number of contexts which use this pattern at index {@code 0},
   *     and the index of each outcome which make up this pattern in indices {@code 1-n}.
   * @return An array of {@link Context} objects.
   * @throws InvalidFormatException Thrown if an outcome pattern count is invalid, the total
   *     does not match the predicate count, or, after {@link #getOutcomes()} has been called,
   *     an outcome index is outside the range of outcomes it read.
   * @throws IOException Thrown if the model file can not be read.
   */
  protected Context[] getParameters(int[][] outcomePatterns) throws IOException {
    Context[] params = new Context[NUM_PREDS];
    int pid = 0;
    for (int[] pattern : outcomePatterns) {
      if (pattern.length == 0) {
        throw new InvalidFormatException("Outcome pattern is empty");
      }
      int count = pattern[0];
      if (count < 0) {
        throw new InvalidFormatException("Outcome pattern count is negative: " + count);
      }
      if (count > NUM_PREDS - pid) {
        throw new InvalidFormatException("Outcome pattern count exceeds remaining predicates: "
            + count + " > " + (NUM_PREDS - pid));
      }

      if (NUM_OUTCOMES >= 0) {
        for (int k = 1; k < pattern.length; k++) {
          if (pattern[k] < 0 || pattern[k] >= NUM_OUTCOMES) {
            throw new InvalidFormatException("Outcome pattern index out of range: " + pattern[k]
                + " not in [0, " + NUM_OUTCOMES + ")");
          }
        }
      }

      //construct outcome pattern
      int[] outcomePattern = new int[pattern.length - 1];
      System.arraycopy(pattern, 1, outcomePattern, 0, pattern.length - 1);

      //populate parameters for each context which uses this outcome pattern.
      for (int j = 0; j < count; j++) {
        double[] contextParameters = new double[pattern.length - 1];
        for (int k = 1; k < pattern.length; k++) {
          contextParameters[k - 1] = readDouble();
        }
        params[pid] = new Context(outcomePattern, contextParameters);
        pid++;
      }
    }
    if (pid != NUM_PREDS) {
      throw new InvalidFormatException("Outcome pattern counts do not match predicate count: " + pid
          + " != " + NUM_PREDS);
    }
    return params;
  }

}
