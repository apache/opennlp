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
package opennlp.it;

import opennlp.tools.models.ClassPathModelLoader;
import opennlp.tools.models.ClassPathModelProvider;
import opennlp.tools.models.DefaultClassPathModelProvider;
import opennlp.tools.models.IndexModelFinder;
import opennlp.tools.models.ModelType;
import opennlp.tools.models.simple.SimpleClassPathModelFinder;
import opennlp.tools.sentdetect.SentenceModel;
import opennlp.tools.tokenize.TokenizerModel;

/**
 * Loads a German sentence detector and an English tokenizer from the classpath and exits with 1
 * if one of them is not found.
 * <p>
 * Without arguments, the {@link DefaultClassPathModelProvider default provider} is used. With an
 * argument, models without an index are searched in the jars that match this mask.
 */
public class Main {

  public static void main(String[] args) throws Exception {
    final ClassPathModelProvider provider = args.length == 0
        ? new DefaultClassPathModelProvider()
        : new DefaultClassPathModelProvider(
            new IndexModelFinder(new SimpleClassPathModelFinder(args[0])), new ClassPathModelLoader());

    check("de sentence detector",
        provider.load("de", ModelType.SENTENCE_DETECTOR, SentenceModel.class));
    check("en tokenizer", provider.load("en", ModelType.TOKENIZER, TokenizerModel.class));
  }

  private static void check(String name, Object model) {
    if (model == null) {
      System.err.println(name + ": not found");
      System.exit(1);
    }
    System.out.println(name + ": loaded");
  }
}
