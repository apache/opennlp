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

package opennlp.tools.ml.model;

import java.util.concurrent.atomic.AtomicBoolean;

import opennlp.tools.ml.AlgorithmType;
import opennlp.tools.util.ext.ProviderSpec;

/**
 * A {@link ModelFormatProvider} named {@code MAXENT} with the default priority, registered twice
 * so that both are tied with the built-in one. It is available only while {@link #AVAILABLE} is set.
 */
public class TiedModelFormatProvider implements ModelFormatProvider {

  static final AtomicBoolean AVAILABLE = new AtomicBoolean();

  @Override
  public String name() {
    return AlgorithmType.MAXENT.getAlgorithmType();
  }

  @Override
  public boolean isAvailable() {
    return AVAILABLE.get();
  }

  @Override
  public ModelFormat create(ProviderSpec spec) {
    throw new UnsupportedOperationException();
  }

  public static class Second extends TiedModelFormatProvider {
  }
}
