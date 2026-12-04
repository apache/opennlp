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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import opennlp.tools.commons.Sample;
import opennlp.tools.tokenize.WhitespaceTokenizer;
import opennlp.tools.util.InvalidFormatException;
import opennlp.tools.util.StringUtil;

/**
 * Represents an pos-tagged {@link Sample sentence}.
 */
public class POSSample implements Sample {

  /**
   * The default separator character between a word token and its POS tag ({@code '_'}).
   *
   * @since 3.1.0
   */
  public static final char DEFAULT_SEPARATOR_CHAR = '_';

  static final String ERR_WHITESPACE_SEPARATOR = "Separator character must not be whitespace!";

  private static final long serialVersionUID = -5782784526335651421L;
  private final List<String> sentence;
  private final List<String> tags;

  private final String[][] additionalContext;

  /**
   * Initializes a {@link POSSample} instance.
   *
   * @param sentence The sentence of tokens to be tagged.
   * @param tags An array of pos tags for each token provided in {@code sentence}.
   */
  public POSSample(String[] sentence, String[] tags) {
    this(sentence, tags, null);
  }

  /**
   * Initializes a {@link POSSample} instance.
   * 
   * @param sentence The sentence to be tagged.
   * @param tags A {@link List} of pos tags for each token provided in {@code sentence}.
   */
  public POSSample(List<String> sentence, List<String> tags) {
    this(sentence, tags, null);
  }

  /**
   * Initializes a {@link POSSample} instance.
   * 
   * @param sentence The sentence to be tagged.
   * @param tags A {@link List} of pos tags for each token provided in {@code sentence}.
   * @param additionalContext A 2D array which holds additional information for the context.
   */
  public POSSample(List<String> sentence, List<String> tags,
      String[][] additionalContext) {
    this.sentence = Collections.unmodifiableList(sentence);
    this.tags = Collections.unmodifiableList(tags);

    checkArguments();
    String[][] ac;
    if (additionalContext != null) {
      ac = new String[additionalContext.length][];

      for (int i = 0; i < additionalContext.length; i++) {
        ac[i] = new String[additionalContext[i].length];
        System.arraycopy(additionalContext[i], 0, ac[i], 0,
            additionalContext[i].length);
      }
    } else {
      ac = null;
    }
    this.additionalContext = ac;
  }

  /**
   * Initializes a {@link POSSample} instance.
   *
   * @param sentence The sentence to be tagged.
   * @param tags An array of pos tags for each token provided in {@code sentence}.
   * @param additionalContext A 2D array which holds additional information for the context.
   */
  public POSSample(String[] sentence, String[] tags, String[][] additionalContext) {
    this(Arrays.asList(sentence), Arrays.asList(tags), additionalContext);
  }

  private void checkArguments() {
    if (sentence.size() != tags.size()) {
      throw new IllegalArgumentException(
        "There must be exactly one tag for each token. tokens: " + sentence.size() +
            ", tags: " + tags.size());
    }

    if (sentence.contains(null)) {
      throw new IllegalArgumentException("null elements are not allowed in sentence tokens!");
    }
    if (tags.contains(null)) {
      throw new IllegalArgumentException("null elements are not allowed in tags!");
    }
  }

  /**
   * @return Retrieves the sentence as array.
   */
  public String[] getSentence() {
    return sentence.toArray(new String[0]);
  }

  /**
   * @return Retrieves the tags as array.
   */
  public String[] getTags() {
    return tags.toArray(new String[0]);
  }

  /**
   * @return Retrieves additional information for the context.
   */
  public String[][] getAdditionalContext() {
    return this.additionalContext;
  }

  /**
   * Formats this sample as space-separated {@code word_tag} tokens using
   * {@link #DEFAULT_SEPARATOR_CHAR} ({@code '_'}).
   *
   * @return The formatted sentence string.
   */
  @Override
  public String toString() {

    StringBuilder result = new StringBuilder();

    for (int i = 0; i < getSentence().length; i++) {
      result.append(getSentence()[i]);
      result.append(DEFAULT_SEPARATOR_CHAR);
      result.append(getTags()[i]);
      result.append(' ');
    }

    if (result.length() > 0) {
      // get rid of last space
      result.setLength(result.length() - 1);
    }

    return result.toString();
  }

  /**
   * Parses a {@code sentenceString} using the default separator character ({@code '_'}).
   * <p>
   * Since 3.1.0, tokens that leave an empty word or tag (such as {@code "_NN"} or
   * {@code "word_"}) are rejected with {@link InvalidFormatException}, so stream callers
   * like {@code WordTagSampleStream} skip sentences containing such tokens with a warning.
   *
   * @param sentenceString The sentence to be parsed.
   * @return A valid {@link POSSample} result.
   *
   * @throws InvalidFormatException Thrown if a token does not contain {@code '_'} or leaves
   *         an empty word or tag.
   * @see #parse(String, char)
   */
  public static POSSample parse(String sentenceString) throws InvalidFormatException {
    return parse(sentenceString, DEFAULT_SEPARATOR_CHAR);
  }

  /**
   * Parses a {@code sentenceString} using the specified {@code separator} character
   * to split each {@code word<separator>tag} token.
   * <p>
   * The last occurrence of {@code separator} in a token is used as the split point,
   * so words that contain the separator character are handled correctly provided that
   * {@code separator} does not occur in any POS tag. Parsed {@link POSSample} instances
   * are still written out with {@link #DEFAULT_SEPARATOR_CHAR} ({@code '_'}) by
   * {@link #toString()}.
   *
   * @param sentenceString The sentence to be parsed.
   * @param separator      The character used to separate a word token from its POS tag.
   *                       Must not be a whitespace character (tokens are split on whitespace
   *                       first) and must not occur in any POS tag. Use
   *                       {@link #DEFAULT_SEPARATOR_CHAR} ({@code '_'}) for the standard
   *                       OpenNLP format.
   * @return A valid {@link POSSample} result.
   *
   * @throws InvalidFormatException Thrown if a token does not contain {@code separator}
   *         or if splitting on {@code separator} leaves an empty word or tag.
   * @throws IllegalArgumentException Thrown if {@code separator} is a whitespace character.
   * @since 3.1.0
   */
  public static POSSample parse(String sentenceString, char separator) throws InvalidFormatException {
    if (StringUtil.isWhitespace(separator)) {
      throw new IllegalArgumentException(ERR_WHITESPACE_SEPARATOR);
    }

    String[] tokenTags = WhitespaceTokenizer.INSTANCE.tokenize(sentenceString);

    String[] sentence = new String[tokenTags.length];
    String[] tags = new String[tokenTags.length];

    for (int i = 0; i < tokenTags.length; i++) {
      int split = tokenTags[i].lastIndexOf(separator);

      if (split == -1) {
        throw new InvalidFormatException("Cannot find \"" + separator
            + "\" inside token '" + tokenTags[i] + "'!");
      }
      if (split == 0 || split == tokenTags[i].length() - 1) {
        throw new InvalidFormatException("Empty word or tag around \"" + separator
            + "\" inside token '" + tokenTags[i] + "'!");
      }

      sentence[i] = tokenTags[i].substring(0, split);
      tags[i] = tokenTags[i].substring(split + 1);
    }

    return new POSSample(sentence, tags);
  }

  @Override
  public int hashCode() {
    return Objects.hash(Arrays.hashCode(getSentence()), Arrays.hashCode(getTags()));
  }

  @Override
  public boolean equals(Object obj) {
    if (obj == this) {
      return true;
    }

    if (obj instanceof POSSample a) {

      return Arrays.equals(getSentence(), a.getSentence())
          && Arrays.equals(getTags(), a.getTags());
    }

    return false;
  }
}
