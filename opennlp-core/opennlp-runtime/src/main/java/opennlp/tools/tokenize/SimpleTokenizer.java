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

package opennlp.tools.tokenize;

import java.util.ArrayList;
import java.util.List;

import opennlp.tools.util.Span;
import opennlp.tools.util.StringUtil;

/**
 * A basic {@link Tokenizer} implementation which performs tokenization
 * using character classes. A combining mark stays in the token of the character before it.
 * At the start of the text and after whitespace it starts a new token.
 * <p>
 * To obtain an instance of this tokenizer use the static final
 * {@link #INSTANCE} field. Use {@link #newInstance(boolean)} for a tokenizer with a
 * non-default {@link #setKeepNewLines(boolean)} setting.
 */
public class SimpleTokenizer extends AbstractTokenizer {

  static class CharacterEnum {
    static final CharacterEnum WHITESPACE = new CharacterEnum("whitespace");
    static final CharacterEnum ALPHABETIC = new CharacterEnum("alphabetic");
    static final CharacterEnum NUMERIC = new CharacterEnum("numeric");
    static final CharacterEnum OTHER = new CharacterEnum("other");

    private final String name;

    private CharacterEnum(String name) {
      this.name = name;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  /**
   * Use this static reference to retrieve an instance of the
   * {@link SimpleTokenizer}.
   * <p>
   * This instance is shared by every caller in the process and must not be reconfigured.
   * Use {@link #newInstance(boolean)} for a tokenizer with a different setting.
   */
  public static final SimpleTokenizer INSTANCE = new SimpleTokenizer();

  private SimpleTokenizer() {
  }

  /**
   * Creates a tokenizer with its own line-break setting, independent of {@link #INSTANCE}.
   * <p>
   * When {@code keepNewLines} is {@code true}, the tokenizer retains all seven Unicode
   * line breaks under {@link opennlp.tools.util.WhitespaceMode#UNICODE}, or only CR/LF
   * under {@link opennlp.tools.util.WhitespaceMode#LEGACY}, as defined by
   * {@link StringUtil#isLineBreak(char)}.
   *
   * @param keepNewLines {@code true} if line separators are returned as tokens.
   * @return A new {@link SimpleTokenizer} with that setting.
   * @since 3.0.1
   */
  public static SimpleTokenizer newInstance(boolean keepNewLines) {
    SimpleTokenizer tokenizer = new SimpleTokenizer();
    tokenizer.setKeepNewLines(keepNewLines);
    return tokenizer;
  }

  @Override
  public Span[] tokenizePos(String s) {
    CharacterEnum charType = CharacterEnum.WHITESPACE;
    CharacterEnum state = charType;

    List<Span> tokens = new ArrayList<>();
    int sl = s.length();
    int start = -1;
    int pc = 0;
    int width;
    for (int ci = 0; ci < sl; ci += width) {
      final int c = s.codePointAt(ci);
      width = Character.charCount(c);
      // A mark extends the open token, whatever its class. Without an open token it starts one.
      if (state != CharacterEnum.WHITESPACE && isMark(c)) {
        continue;
      }
      if (StringUtil.isWhitespace(c)) {
        charType = CharacterEnum.WHITESPACE;
      }
      else if (Character.isAlphabetic(c)) {
        charType = CharacterEnum.ALPHABETIC;
      }
      else if (Character.isDigit(c)) {
        charType = CharacterEnum.NUMERIC;
      }
      else {
        charType = CharacterEnum.OTHER;
      }
      if (state == CharacterEnum.WHITESPACE) {
        if (charType != CharacterEnum.WHITESPACE) {
          start = ci;
        }
      }
      else {
        if (charType != state || charType == CharacterEnum.OTHER && c != pc) {
          tokens.add(new Span(start, ci));
          start = ci;
        }
      }
      // Every line break is a single UTF-16 unit.
      if (keepNewLines && width == 1 && StringUtil.isLineBreak((char) c)) {
        tokens.add(new Span(ci, ci + 1));
        start = ci + 1;
      }
      state = charType;
      pc = c;
    }
    if (charType != CharacterEnum.WHITESPACE) {
      tokens.add(new Span(start, sl));
    }
    return tokens.toArray(new Span[0]);
  }

  private static boolean isMark(int codePoint) {
    final int type = Character.getType(codePoint);
    return type == Character.NON_SPACING_MARK
        || type == Character.COMBINING_SPACING_MARK
        || type == Character.ENCLOSING_MARK;
  }

}
