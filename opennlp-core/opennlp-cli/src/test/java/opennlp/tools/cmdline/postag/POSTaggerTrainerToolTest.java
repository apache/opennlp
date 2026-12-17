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

package opennlp.tools.cmdline.postag;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import nl.altindag.log.LogCaptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import opennlp.tools.AbstractTempDirTest;
import opennlp.tools.cmdline.CmdLineUtil;
import opennlp.tools.cmdline.StreamFactoryRegistry;
import opennlp.tools.postag.POSModel;
import opennlp.tools.postag.POSTagFormat;
import opennlp.tools.postag.POSTaggerME;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link POSTaggerTrainerTool} and CLI {@code -separator} wiring.
 */
public class POSTaggerTrainerToolTest extends AbstractTempDirTest {

  private static final String SLASH_SAMPLE_SENTENCES =
      """
      The/DET day/NOUN has/AUX just/ADV started/VERB ./PUNCT
      The/DET sun/NOUN shines/VERB brightly/ADV today/NOUN ./PUNCT
      The/DET bird/NOUN sings/VERB loudly/ADV now/ADV ./PUNCT
      The/DET cat/NOUN sleeps/VERB quietly/ADV here/ADV ./PUNCT
      The/DET dog/NOUN runs/VERB quickly/ADV outside/ADV ./PUNCT
      The/DET wind/NOUN blows/VERB gently/ADV tonight/ADV ./PUNCT
      """;

  @BeforeAll
  static void prepare() {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    context.getLogger(CmdLineUtil.class).setLevel(Level.INFO);
    context.getLogger(POSTaggerEvaluatorTool.class).setLevel(Level.INFO);
  }

  @AfterAll
  static void cleanup() {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    context.getLogger(CmdLineUtil.class).setLevel(Level.OFF);
    context.getLogger(POSTaggerEvaluatorTool.class).setLevel(Level.OFF);
  }

  @Test
  void testHelpMentionsSeparatorOption() {
    String help = new POSTaggerTrainerTool().getHelp("");
    String normalized = help.replaceAll("\\s+", " ");
    assertTrue(help.contains("-separator char"), "Expected -separator option in help: " + help);
    assertTrue(normalized.contains("must not appear in any tag"),
        "Expected tag restriction in help: " + help);
    assertTrue(normalized.contains("written out with '_'"),
        "Expected underscore output note in help: " + help);
  }

  @Test
  void testTrainAndEvaluateWithCustomSeparator() throws IOException {
    Path trainFile = tempDir.resolve("pos-slash.train");
    Files.writeString(trainFile, SLASH_SAMPLE_SENTENCES, StandardCharsets.UTF_8);
    File modelFile = tempDir.resolve("pos-slash-model.bin").toFile();

    try (LogCaptor cmdLog = LogCaptor.forClass(CmdLineUtil.class);
         LogCaptor evalLog = LogCaptor.forClass(POSTaggerEvaluatorTool.class)) {
      String[] trainArgs = {
          "-model", modelFile.getAbsolutePath(),
          "-lang", "eng",
          "-data", trainFile.toAbsolutePath().toString(),
          "-encoding", "UTF-8",
          "-separator", "/"
      };

      new POSTaggerTrainerTool().run(StreamFactoryRegistry.DEFAULT_FORMAT, trainArgs);
      assertTrue(modelFile.exists());
      assertTrue(cmdLog.getInfoLogs().stream()
          .anyMatch(msg -> msg.startsWith("Wrote pos tagger model to path:")));

      POSModel model = new POSModel(modelFile);
      String[] predicted = new POSTaggerME(model, POSTagFormat.CUSTOM)
          .tag(new String[]{"The", "day"});
      assertEquals(2, predicted.length);
      assertEquals("DET", predicted[0]);
      assertEquals("NOUN", predicted[1]);

      String[] evalArgs = {
          "-model", modelFile.getAbsolutePath(),
          "-data", trainFile.toAbsolutePath().toString(),
          "-encoding", "UTF-8",
          "-separator", "/"
      };
      new POSTaggerEvaluatorTool().run(StreamFactoryRegistry.DEFAULT_FORMAT, evalArgs);
      assertTrue(evalLog.getInfoLogs().stream()
          .anyMatch(msg -> msg.startsWith("Accuracy: ")));
    }
  }
}
