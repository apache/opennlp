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


package opennlp.tools.tokenize.lang;

import java.util.regex.Pattern;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class FactoryTest {

  private final Pattern catalan = new Factory().getAlphanumeric("ca");

  /**
   * Words with the Catalan geminated L (l·l) are single alphanumeric tokens.
   */
  @ParameterizedTest
  @ValueSource(strings = {"cel·la", "goril·la", "instal·lar", "col·legi", "cella"})
  void testCatalanMiddleDotWordIsAccepted(String word) {
    Assertions.assertTrue(catalan.matcher(word).matches(), word);
  }

  /**
   * The middle dot U+00B7 cannot open a token.
   */
  @ParameterizedTest
  @ValueSource(strings = {"·la", "·cel·la", "·", ""})
  void testCatalanMiddleDotCannotStartToken(String input) {
    Assertions.assertFalse(catalan.matcher(input).matches(), input);
  }
}
