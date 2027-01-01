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

import java.io.DataOutputStream;

/**
 * Creates the reader and the writer of the models of one {@link opennlp.tools.ml.AlgorithmType}.
 *
 * @see ModelFormatProvider
 * @since 3.1.0
 */
public interface ModelFormat {

  /**
   * @param dataReader The source of the model. Must not be {@code null}.
   * @return A new reader of the model. Never {@code null}.
   * @throws IllegalArgumentException Thrown if {@code dataReader} is {@code null}.
   */
  AbstractModelReader createReader(DataReader dataReader);

  /**
   * @param model The model to write. Must not be {@code null}.
   * @param out The target of the model. Must not be {@code null}.
   * @return A new writer of {@code model} to {@code out}. Never {@code null}.
   * @throws IllegalArgumentException Thrown if an argument is {@code null}.
   */
  AbstractModelWriter createWriter(AbstractModel model, DataOutputStream out);
}
