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

public class SuffixFeatureGeneratorTest {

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

    AdaptiveFeatureGenerator generator = new SuffixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(2, features.size());
    Assertions.assertEquals("suf=s", features.get(0));
    Assertions.assertEquals("suf=is", features.get(1));

  }

  @Test
  void lengthTest2() {

    String[] testSentence = new String[] {"This", "is", "an", "example", "sentence"};

    int testTokenIndex = 3;
    int suffixLength = 5;

    AdaptiveFeatureGenerator generator = new SuffixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(5, features.size());
    Assertions.assertEquals("suf=e", features.get(0));
    Assertions.assertEquals("suf=le", features.get(1));
    Assertions.assertEquals("suf=ple", features.get(2));
    Assertions.assertEquals("suf=mple", features.get(3));
    Assertions.assertEquals("suf=ample", features.get(4));

  }

  @Test
  void lengthTest3() {

    String[] testSentence = new String[] {"This", "is", "an", "example", "sentence"};

    int testTokenIndex = 1;
    int suffixLength = 5;

    AdaptiveFeatureGenerator generator = new SuffixFeatureGenerator(suffixLength);

    generator.createFeatures(features, testSentence, testTokenIndex, null);

    Assertions.assertEquals(2, features.size());
    Assertions.assertEquals("suf=s", features.get(0));
    Assertions.assertEquals("suf=is", features.get(1));

  }

  /**
   * A character outside the Basic Multilingual Plane is one character, so a suffix
   * never starts between its two UTF-16 units.
   */
  @Test
  void testSupplementaryCharacterIsOneCharacter() {
    // U+20BB7, the variant of the first character of "Yoshinoya" (CJK Extension B).
    final String yoshi = "\uD842\uDFB7";

    new SuffixFeatureGenerator().createFeatures(features,
        new String[] {"\u5BB6\u91CE" + yoshi}, 0, null);

    Assertions.assertEquals(List.of("suf=" + yoshi, "suf=\u91CE" + yoshi,
        "suf=\u5BB6\u91CE" + yoshi), features);
  }

  /**
   * The configured length counts characters, not UTF-16 units.
   */
  @Test
  void testSupplementaryCharactersCountTowardLength() {
    final String yoshi = "\uD842\uDFB7";

    new SuffixFeatureGenerator(2).createFeatures(features,
        new String[] {"\u5BB6" + yoshi + yoshi}, 0, null);

    Assertions.assertEquals(List.of("suf=" + yoshi, "suf=" + yoshi + yoshi), features);
  }

  /**
   * An unpaired surrogate is kept as it is and does not make the generator fail.
   */
  @Test
  void testUnpairedSurrogate() {
    new SuffixFeatureGenerator().createFeatures(features,
        new String[] {"a\uDFB7b"}, 0, null);

    Assertions.assertEquals(List.of("suf=b", "suf=\uDFB7b", "suf=a\uDFB7b"), features);
  }
}
