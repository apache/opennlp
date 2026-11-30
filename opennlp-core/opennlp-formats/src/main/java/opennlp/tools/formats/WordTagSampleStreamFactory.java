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

package opennlp.tools.formats;

import opennlp.tools.cmdline.ArgumentParser.OptionalParameter;
import opennlp.tools.cmdline.ArgumentParser.ParameterDescription;
import opennlp.tools.cmdline.StreamFactoryRegistry;
import opennlp.tools.cmdline.TerminateToolException;
import opennlp.tools.cmdline.params.BasicFormatParams;
import opennlp.tools.commons.Internal;
import opennlp.tools.postag.POSSample;
import opennlp.tools.postag.WordTagSampleStream;
import opennlp.tools.util.ObjectStream;
import opennlp.tools.util.StringUtil;

/**
 * <b>Note:</b>
 * Do not use this class, internal use only!
 */
@Internal
public class WordTagSampleStreamFactory extends
        AbstractSampleStreamFactory<POSSample, WordTagSampleStreamFactory.Parameters> {

  public interface Parameters extends BasicFormatParams {

    @OptionalParameter(defaultValue = "_")
    @ParameterDescription(valueName = "char",
        description = "non-whitespace character used to separate a word from its POS tag "
            + "(must not appear in any tag; samples are still written out with '_'), "
            + "default is '_'.")
    String getSeparator();
  }

  public static void registerFactory() {
    StreamFactoryRegistry.registerFactory(POSSample.class,
        StreamFactoryRegistry.DEFAULT_FORMAT, new WordTagSampleStreamFactory(Parameters.class));
  }

  protected WordTagSampleStreamFactory(Class<Parameters> params) {
    super(params);
  }

  @Override
  public ObjectStream<POSSample> create(String[] args) {
    Parameters params = validateBasicFormatParameters(args, Parameters.class);
    char separator = parseSeparator(params.getSeparator());
    ObjectStream<String> lineStream = readData(args, Parameters.class);
    return new WordTagSampleStream(lineStream, separator);
  }

  private static char parseSeparator(String separatorParam) {
    if (separatorParam == null || separatorParam.length() != 1) {
      throw new TerminateToolException(1,
          "Separator must be a single character, got: '" + separatorParam + "'");
    }
    char separator = separatorParam.charAt(0);
    if (StringUtil.isWhitespace(separator)) {
      throw new TerminateToolException(1, "Separator must not be a whitespace character!");
    }
    return separator;
  }

}
