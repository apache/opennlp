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

package opennlp.tools.sentdetect.lang;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests for {@link Factory#getEOSCharacters(String)}. Non-ASCII characters are written as
 * Unicode escapes, so that the source encoding cannot change what is asserted.
 */
public class FactoryTest {

  /** U+3002, U+FF01, U+FF1F, then the half-width {@code ! ?} and U+300D. */
  private static final char[] JAPANESE = {'\u3002', '\uFF01', '\uFF1F', '!', '?', '\u300D'};

  /** U+0964 (danda), then {@code ? ! .}. */
  private static final char[] HINDI = {'\u0964', '?', '!', '.'};

  /** U+06D4, U+061F, then {@code ! .}. */
  private static final char[] URDU = {'\u06D4', '\u061F', '!', '.'};

  /** U+061F, then {@code . ! ?}. */
  private static final char[] ARABIC = {'\u061F', '.', '!', '?'};

  private static final char[] DEFAULT = {'.', '!', '?'};

  private final Factory factory = new Factory();

  @ParameterizedTest
  @ValueSource(strings = {"ja", "jpn"})
  void testJapanese(String languageCode) {
    assertArrayEquals(JAPANESE, factory.getEOSCharacters(languageCode));
    assertSame(Factory.jpnEosCharacters, factory.getEOSCharacters(languageCode));
  }

  @ParameterizedTest
  @ValueSource(strings = {"hi", "hin"})
  void testHindi(String languageCode) {
    assertArrayEquals(HINDI, factory.getEOSCharacters(languageCode));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ur", "urd"})
  void testUrdu(String languageCode) {
    assertArrayEquals(URDU, factory.getEOSCharacters(languageCode));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ar", "ara"})
  void testArabicEOSCharacters(String languageCode) {
    assertArrayEquals(ARABIC, factory.getEOSCharacters(languageCode));
  }

  @ParameterizedTest
  @ValueSource(strings = {"en", "eng", "de", "xx", ""})
  void testUnknownCodeFallsBackToDefault(String languageCode) {
    assertArrayEquals(DEFAULT, factory.getEOSCharacters(languageCode));
    assertSame(Factory.defaultEosCharacters, factory.getEOSCharacters(languageCode));
  }

  @Test
  void testNullCodeFallsBackToDefault() {
    assertArrayEquals(DEFAULT, factory.getEOSCharacters(null));
  }

  @Test
  void testThaiAndPortugueseUnchanged() {
    assertArrayEquals(new char[] {' ', '\n'}, factory.getEOSCharacters("th"));
    assertArrayEquals(new char[] {' ', '\n'}, factory.getEOSCharacters("tha"));
    assertSame(Factory.ptEosCharacters, factory.getEOSCharacters("pt"));
    assertSame(Factory.ptEosCharacters, factory.getEOSCharacters("por"));
  }
}
