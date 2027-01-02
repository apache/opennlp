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

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class PrefixFeatureGeneratorTest {

  private List<String> features;

  @BeforeEach
  void setUp()  {
    features = new ArrayList<>();
  }

  @Test
  void lengthTest1() {

    String[] testSentence = new String[] {"This", "is", "an", "example", "sentence"};

    int testTokenIndex = 0;
    int suffixLength = 2;

    AdaptiveFeatureGenerator generator = new PrefixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(2, features.size());
    Assertions.assertEquals("pre=T", features.get(0));
    Assertions.assertEquals("pre=Th", features.get(1));

  }

  @Test
  void lengthTest2() {

    String[] testSentence = new String[] {"This", "is", "an", "example", "sentence"};

    int testTokenIndex = 3;
    int suffixLength = 5;

    AdaptiveFeatureGenerator generator = new PrefixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(5, features.size());
    Assertions.assertEquals("pre=e", features.get(0));
    Assertions.assertEquals("pre=ex", features.get(1));
    Assertions.assertEquals("pre=exa", features.get(2));
    Assertions.assertEquals("pre=exam", features.get(3));
    Assertions.assertEquals("pre=examp", features.get(4));

  }

  @Test
  void lengthTest3() {

    String[] testSentence = new String[] {"This", "is", "an", "example", "sentence"};

    int testTokenIndex = 1;
    int suffixLength = 5;

    AdaptiveFeatureGenerator generator = new PrefixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(2, features.size());
    Assertions.assertEquals("pre=i", features.get(0));
    Assertions.assertEquals("pre=is", features.get(1));

  }

  /**
   * A character outside the Basic Multilingual Plane is one character, so a prefix
   * never ends between its two UTF-16 units.
   */
  @Test
  void testSupplementaryCharacterIsOneCharacter() {
    // U+20BB7, the variant of the first character of "Yoshinoya" (CJK Extension B).
    final String yoshi = "\uD842\uDFB7";

    new PrefixFeatureGenerator().createFeatures(features,
        new String[] {yoshi + "\u91CE\u5BB6"}, 0, null);

    Assertions.assertEquals(List.of("pre=" + yoshi, "pre=" + yoshi + "\u91CE",
        "pre=" + yoshi + "\u91CE\u5BB6"), features);
  }

  /**
   * The configured length counts characters, not UTF-16 units.
   */
  @Test
  void testSupplementaryCharactersCountTowardLength() {
    final String yoshi = "\uD842\uDFB7";

    new PrefixFeatureGenerator(2).createFeatures(features,
        new String[] {yoshi + yoshi + "\u91CE"}, 0, null);

    Assertions.assertEquals(List.of("pre=" + yoshi, "pre=" + yoshi + yoshi), features);
  }

  /**
   * An unpaired surrogate is kept as it is and does not make the generator fail.
   */
  @Test
  void testUnpairedSurrogate() {
    new PrefixFeatureGenerator().createFeatures(features,
        new String[] {"a\uD842b"}, 0, null);

    Assertions.assertEquals(List.of("pre=a", "pre=a\uD842", "pre=a\uD842b"), features);
  }
}
