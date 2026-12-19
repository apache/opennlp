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

package opennlp.tools.sentdetect;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import opennlp.tools.dictionary.Dictionary;
import opennlp.tools.ml.model.MaxentModel;
import opennlp.tools.sentdetect.DummySentenceDetectorFactory.DummyDictionary;
import opennlp.tools.sentdetect.DummySentenceDetectorFactory.DummyEOSScanner;
import opennlp.tools.sentdetect.DummySentenceDetectorFactory.DummySDContextGenerator;
import opennlp.tools.sentdetect.lang.Factory;
import opennlp.tools.sentdetect.lang.th.SentenceContextGenerator;

/**
 * Tests for the {@link SentenceDetectorME} class.
 */
public class SentenceDetectorFactoryTest extends AbstractSentenceDetectorTest {

  private static final String ARABIC_TEXT =
      "\u0647\u0644 \u0648\u0635\u0644\u062A\u061F \u0646\u0639\u0645 \u0648\u0635\u0644\u062A.";

  @Test
  void testDefault() throws IOException {

    Dictionary dic = loadAbbDictionary(Locale.ENGLISH);

    char[] eos = {'.', '?'};
    SentenceModel sdModel = train(
            new SentenceDetectorFactory("eng", true, dic, eos), Locale.ENGLISH);

    SentenceDetectorFactory factory = sdModel.getFactory();
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    sdModel.serialize(out);
    ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());

    SentenceModel fromSerialized = new SentenceModel(in);

    factory = fromSerialized.getFactory();
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());
  }

  @Test
  void testNullDict() throws IOException {
    Dictionary dic = null;

    char[] eos = {'.', '?'};
    SentenceModel sdModel = train(
            new SentenceDetectorFactory("eng", true, dic, eos), Locale.ENGLISH);

    SentenceDetectorFactory factory = sdModel.getFactory();
    Assertions.assertNull(factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    sdModel.serialize(out);
    ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());

    SentenceModel fromSerialized = new SentenceModel(in);

    factory = fromSerialized.getFactory();
    Assertions.assertNull(factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());
  }

  @Test
  void testDefaultEOS() throws IOException {
    Dictionary dic = null;

    char[] eos = null;
    SentenceModel sdModel = train(
            new SentenceDetectorFactory("eng", true, dic, eos), Locale.ENGLISH);

    SentenceDetectorFactory factory = sdModel.getFactory();
    Assertions.assertNull(factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(Factory.defaultEosCharacters, factory.getEOSCharacters());

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    sdModel.serialize(out);
    ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());

    SentenceModel fromSerialized = new SentenceModel(in);

    factory = fromSerialized.getFactory();
    Assertions.assertNull(factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DefaultSDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DefaultEndOfSentenceScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(Factory.defaultEosCharacters, factory.getEOSCharacters());
  }

  @Test
  void testDummyFactory() throws IOException {

    Dictionary dic = loadAbbDictionary(Locale.ENGLISH);

    char[] eos = {'.', '?'};
    SentenceModel sdModel = train(
            new DummySentenceDetectorFactory("eng", true, dic, eos), Locale.ENGLISH);

    SentenceDetectorFactory factory = sdModel.getFactory();
    Assertions.assertInstanceOf(DummyDictionary.class, factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DummySDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DummyEOSScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    sdModel.serialize(out);
    ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());

    SentenceModel fromSerialized = new SentenceModel(in);

    factory = fromSerialized.getFactory();
    Assertions.assertInstanceOf(DummyDictionary.class, factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DummySDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DummyEOSScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());

    Assertions.assertEquals(factory.getAbbreviationDictionary(), sdModel.getAbbreviations());
    Assertions.assertArrayEquals(factory.getEOSCharacters(), sdModel.getEosCharacters());
  }

  @Test
  void testCreateDummyFactory() throws IOException {
    Dictionary dic = loadAbbDictionary(Locale.ENGLISH);
    char[] eos = {'.', '?'};

    SentenceDetectorFactory factory = SentenceDetectorFactory.create(
        DummySentenceDetectorFactory.class.getCanonicalName(), "spa", false,
        dic, eos);

    Assertions.assertInstanceOf(DummyDictionary.class, factory.getAbbreviationDictionary());
    Assertions.assertInstanceOf(DummySDContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertInstanceOf(DummyEOSScanner.class, factory.getEndOfSentenceScanner());
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());
  }

  @ParameterizedTest
  @ValueSource(strings = {"ar", "ara"})
  void testArabicSentenceEndCandidates(String languageCode) {
    EndOfSentenceScanner scanner = new Factory().createEndOfSentenceScanner(languageCode);
    Assertions.assertEquals(List.of(7, 17), scanner.getPositions(ARABIC_TEXT));
  }

  @Test
  void testExplicitEOSCharactersTakePrecedenceForArabic() {
    char[] custom = {'.'};
    SentenceDetectorFactory factory = new SentenceDetectorFactory("ar", false, null, custom);
    Assertions.assertEquals(List.of(17), factory.getEndOfSentenceScanner().getPositions(ARABIC_TEXT));
  }

  @Test
  void testLoadedModelWithoutEOSEntryUsesModelLanguage() throws IOException {
    SentenceModel model = loadModelWithoutEOSEntry("jpn");
    Assertions.assertNull(model.getManifestProperty("eosCharacters"));

    // Scanner and context generator are requested before getLanguageCode() ran.
    assertJpnEosCharactersUsed(model.getFactory());
  }

  @Test
  void testLoadedModelWithEmptyEOSEntryUsesModelLanguage() throws IOException {
    SentenceModel model = new SentenceModel("jpn", trainMaxentModel(), Map.of(),
        new SentenceDetectorFactory("jpn", true, null, new char[0]));
    SentenceModel loaded = serializeAndReload(model);
    Assertions.assertEquals("", loaded.getManifestProperty("eosCharacters"));

    assertJpnEosCharactersUsed(loaded.getFactory());
  }

  @Test
  void testLoadedModelWithoutEOSEntryKeepsThaiContextGenerator() throws IOException {
    SentenceModel model = loadModelWithoutEOSEntry("tha");
    SentenceDetectorFactory factory = model.getFactory();

    Assertions.assertInstanceOf(SentenceContextGenerator.class, factory.getSDContextGenerator());
    Assertions.assertEquals(List.of(1), factory.getEndOfSentenceScanner().getPositions("a b"));
  }

  @Test
  void testLoadedModelWithEOSEntryPrefersManifestCharacters() throws IOException {
    char[] eos = {'.', '!', '?'};
    SentenceModel model = new SentenceModel("jpn", trainMaxentModel(), Map.of(),
        new SentenceDetectorFactory("jpn", true, null, eos));
    SentenceModel loaded = serializeAndReload(model);

    SentenceDetectorFactory factory = loaded.getFactory();
    Assertions.assertArrayEquals(eos, factory.getEOSCharacters());
    Assertions.assertEquals(List.of(3), factory.getEndOfSentenceScanner().getPositions("a。b.c"));
    Assertions.assertTrue(List.of(factory.getSDContextGenerator().getContext("x。y。z", 3))
        .contains("x=x。y"));
  }

  private static void assertJpnEosCharactersUsed(SentenceDetectorFactory factory) {
    EndOfSentenceScanner scanner = factory.getEndOfSentenceScanner();
    Assertions.assertEquals(List.of(1), scanner.getPositions("a。b.c"));

    SDContextGenerator contextGenerator = factory.getSDContextGenerator();
    Assertions.assertTrue(List.of(contextGenerator.getContext("x。y。z", 3)).contains("x=。y"));
  }

  private static MaxentModel trainMaxentModel() throws IOException {
    return train(new SentenceDetectorFactory("eng", true, null, null), Locale.ENGLISH)
        .getMaxentModel();
  }

  private static SentenceModel loadModelWithoutEOSEntry(String languageCode) throws IOException {
    return serializeAndReload(new SentenceModel(languageCode, trainMaxentModel(),
        Map.of("useTokenEnd", "true"), null));
  }

  private static SentenceModel serializeAndReload(SentenceModel model) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    model.serialize(out);
    return new SentenceModel(new ByteArrayInputStream(out.toByteArray()));
  }

}
