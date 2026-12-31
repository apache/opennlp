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


package opennlp.tools.util.featuregen;

import opennlp.tools.util.CompatibilityMode;

/**
 * This class provide common utilities for feature generation.
 */
public class FeatureGeneratorUtil {

  /**
   * Generates a class name for the specified token.
   * The classes are as follows where the first matching class is used:
   * <ul>
   * <li>jah - Japanese Hiragana</li>
   * <li>jak - Japanese Katakana</li>
   * <li>lc - lowercase alphabetic</li>
   * <li>2d - two digits </li>
   * <li>4d - four digits </li>
   * <li>an - alpha-numeric </li>
   * <li>dd - digits and dashes </li>
   * <li>ds - digits and slashes </li>
   * <li>dc - digits and commas </li>
   * <li>dp - digits and periods </li>
   * <li>num - digits </li>
   * <li>sc - single capital letter </li>
   * <li>ac - all capital letters </li>
   * <li>cp - a single capital letter followed by a period </li>
   * <li>ic - initial capital letter </li>
   * <li>other - other </li>
   * </ul>
   * @param token A token or word.
   * @return The class name that the specified token belongs in.
   */
  public static String tokenFeature(String token) {

    StringPattern pattern = StringPattern.recognize(token);

    String feat;
    if (pattern.isAllHiragana()) {
      feat = "jah";
    }
    else if (pattern.isAllKatakana()) {
      feat = "jak";
    }
    else if (pattern.isAllLowerCaseLetter()) {
      feat = "lc";
    }
    else if (pattern.digits() == 2) {
      feat = "2d";
    }
    else if (pattern.digits() == 4) {
      feat = "4d";
    }
    else if (pattern.containsDigit()) {
      if (pattern.containsLetters()) {
        feat = "an";
      }
      else if (pattern.containsHyphen()) {
        feat = "dd";
      }
      else if (pattern.containsSlash()) {
        feat = "ds";
      }
      else if (pattern.containsComma()) {
        feat = "dc";
      }
      else if (pattern.containsPeriod()) {
        feat = "dp";
      }
      else {
        feat = "num";
      }
    }
    else if (pattern.isAllCapitalLetter()) {
      if (token.codePointCount(0, token.length()) == 1) {
        feat = "sc";
      }
      else {
        feat = "ac";
      }
    }
    else if (isCapPeriod(token)) {
      feat = "cp";
    }
    else if (pattern.isInitialCapitalLetter()) {
      feat = "ic";
    }
    else {
      feat = "other";
    }

    return (feat);
  }

  private static final char A_UMLAUT = '\u00C4';
  private static final char O_UMLAUT = '\u00D6';
  private static final char U_UMLAUT = '\u00DC';
  private static final char PERIOD = '.';

  /**
   * Tests for one uppercase code point followed by a period, and nothing else. Any script
   * counts, including the supplementary planes. Under {@link CompatibilityMode#LEGACY} the
   * pre-3.0.0 shape applies instead, see {@link #isLegacyCapPeriod(String)}.
   *
   * @param token The token.
   * @return {@code true} for exactly that shape.
   */
  private static boolean isCapPeriod(String token) {
    if (CompatibilityMode.current() == CompatibilityMode.LEGACY) {
      return isLegacyCapPeriod(token);
    }
    if (token.isEmpty()) {
      return false;
    }
    final int first = token.codePointAt(0);
    final int periodOffset = Character.charCount(first);
    return Character.isUpperCase(first) && periodOffset + 1 == token.length()
        && token.charAt(periodOffset) == PERIOD;
  }

  /**
   * The pre-3.0.0 shape, kept for {@link CompatibilityMode#LEGACY}: an ASCII capital or one of
   * {@code Ä}, {@code Ö}, {@code Ü}, then a period, then the end of the token or one line
   * terminator, which the {@code $} of the pattern {@code ^[A-ZÄÖÜ]\\.$} accepted.
   *
   * @param token The token.
   * @return {@code true} for exactly that shape.
   */
  private static boolean isLegacyCapPeriod(String token) {
    if (token.length() < 2 || token.charAt(1) != PERIOD) {
      return false;
    }
    final char first = token.charAt(0);
    final boolean capital = (first >= 'A' && first <= 'Z')
        || first == A_UMLAUT || first == O_UMLAUT || first == U_UMLAUT;
    if (!capital) {
      return false;
    }
    final int rest = token.length() - 2;
    if (rest == 0) {
      return true;
    }
    final char third = token.charAt(2);
    if (rest == 1) {
      return third == '\n' || third == '\r' || third == '\u0085' || third == '\u2028'
          || third == '\u2029';
    }
    return rest == 2 && third == '\r' && token.charAt(3) == '\n';
  }
}
