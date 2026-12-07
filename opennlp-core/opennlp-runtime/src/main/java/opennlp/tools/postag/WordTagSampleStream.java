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


package opennlp.tools.postag;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.util.FilterObjectStream;
import opennlp.tools.util.InvalidFormatException;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.StringUtil;

/**
 * A {@link FilterObjectStream stream filter} which reads a sentence per line that contains
 * words and tags in {@code word<separator>tag} format and outputs {@link POSSample} objects.
 * The separator character defaults to {@link POSSample#DEFAULT_SEPARATOR_CHAR} ({@code '_'}),
 * must not be whitespace, and must not appear in any POS tag. Parsed {@link POSSample} objects
 * are still written out with {@code '_'} via {@link POSSample#toString()}.
 */
public class WordTagSampleStream extends FilterObjectStream<String, POSSample> {

  private static final Logger logger = LoggerFactory.getLogger(WordTagSampleStream.class);

  private final char separator;

  /**
   * Initializes a {@link WordTagSampleStream} using the default separator ({@code '_'}).
   *
   * @param sentences The {@link ObjectStream sentences} to wrap.
   */
  public WordTagSampleStream(ObjectStream<String> sentences) {
    this(sentences, POSSample.DEFAULT_SEPARATOR_CHAR);
  }

  /**
   * Initializes a {@link WordTagSampleStream} with a configurable separator character.
   *
   * @param sentences The {@link ObjectStream sentences} to wrap.
   * @param separator The character used to separate a word token from its POS tag.
   *                  Must not be a whitespace character and must not occur in any POS tag.
   *                  Samples are still serialized with {@code '_'} via
   *                  {@link POSSample#toString()}.
   * @throws IllegalArgumentException Thrown if {@code separator} is a whitespace character.
   * @since 3.1.0
   */
  public WordTagSampleStream(ObjectStream<String> sentences, char separator) {
    super(sentences);
    if (StringUtil.isWhitespace(separator)) {
      throw new IllegalArgumentException("Separator character must not be whitespace!");
    }
    this.separator = separator;
  }

  /**
   * Reads the next tokens and parses it into the next {@link POSSample} object.
   * <p>
   * If an error occurs an empty {@link POSSample} object is returned
   * and a warning message is logged. Usually it does not matter if one
   * or many sentences are ignored.
   *
   * @return A valid {@link POSSample} or {@code null} if the
   *         {@link ObjectStream stream} is exhausted.
   *
   * @throws IOException Thrown if IO errors occurred during read.
   */
  @Override
  public POSSample read() throws IOException {

    String sentence = samples.read();

    if (sentence != null) {
      POSSample sample;
      try {
        sample = POSSample.parse(sentence, separator);
      } catch (InvalidFormatException e) {
        logger.warn("Error during parsing, ignoring sentence: {}", sentence, e);
        sample = new POSSample(new String[]{}, new String[]{});
      }
      return sample;
    }
    else {
      return null; // sentences stream is exhausted
    }
  }
}
