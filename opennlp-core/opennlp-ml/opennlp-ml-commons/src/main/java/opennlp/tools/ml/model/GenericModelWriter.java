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
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.Optional;
import java.util.zip.GZIPOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.ml.AlgorithmType;
import opennlp.tools.util.ext.ExtensionLoader;
import opennlp.tools.util.ext.ProviderResolutionException;
import opennlp.tools.util.ext.ProviderSpec;
import opennlp.tools.util.ext.Providers;

/**
 * An generic {@link AbstractModelWriter} implementation.
 *
 * @see AbstractModelWriter
 */
public class GenericModelWriter extends AbstractModelWriter {

  private static final Logger logger = LoggerFactory.getLogger(GenericModelWriter.class);

  private AbstractModelWriter delegateWriter;

  /**
   * Initializes a {@link GenericModelWriter} for an {@link AbstractModel}
   * with an associated {@link File} the model shall be written to.
   *
   * @param model The {@link AbstractModel model} to write out.
   * @param file The {@link File} that used to be written to.
   *
   * @throws IOException Thrown if IO errors occurred.
   */
  public GenericModelWriter(AbstractModel model, File file) throws IOException {
    String filename = file.getName();
    OutputStream os;
    // handle the zipped/not zipped distinction
    if (filename.endsWith(".gz")) {
      os = new GZIPOutputStream(new FileOutputStream(file));
      filename = filename.substring(0, filename.length() - 3);
    } else {
      os = new FileOutputStream(file);
    }

    init(model, new DataOutputStream(os));
  }

  /**
   * Initializes a {@link GenericModelWriter} for an {@link AbstractModel}
   * with an associated {@link DataOutputStream} the model shall be written to.
   *
   * @param model The {@link AbstractModel model} to write out.
   * @param dos The {@link DataOutputStream} that used to be written to.
   */
  public GenericModelWriter(AbstractModel model, DataOutputStream dos) {
    init(model, dos);
  }

  private void init(AbstractModel model, DataOutputStream dos) {
    this.delegateWriter = fromType(model.getModelType(), model, dos);
  }

  /**
   * Creates the delegate writer for the given {@link AlgorithmType} through the
   * {@link ModelFormatProvider} named after the type or, if none resolves, from the writer class
   * of the type, which has to reside in a package permitted by the {@link ExtensionLoader}.
   *
   * @param type The {@link AlgorithmType} to create a writer for.
   * @param model The {@link AbstractModel model} to write out.
   * @param dos The {@link DataOutputStream} that used to be written to.
   * @return The delegate {@link AbstractModelWriter}.
   * @throws opennlp.tools.util.ext.ExtensionNotLoadedException Thrown if the writer class is
   *         not in an allowed package or is not an {@link AbstractModelWriter}.
   * @throws RuntimeException Thrown if the writer class is not available or could not be
   *         instantiated.
   */
  private AbstractModelWriter fromType(AlgorithmType type, AbstractModel model, DataOutputStream dos) {
    final Optional<ModelFormatProvider> format = format(type);
    if (format.isPresent()) {
      return format.get().create(ProviderSpec.empty()).createWriter(model, dos);
    }
    try {
      final Class<? extends AbstractModelWriter> writerClass =
          ExtensionLoader.loadExtensionClass(AbstractModelWriter.class, type.getWriterClazz());

      return writerClass
          .getDeclaredConstructor(AbstractModel.class, DataOutputStream.class)
          .newInstance(model, dos);

    } catch (ClassNotFoundException e) {
      throw new RuntimeException("Given writer is not available in the classpath!", e);
    } catch (InvocationTargetException | InstantiationException | IllegalAccessException |
             NoSuchMethodException e) {
      throw new RuntimeException("Problem instantiating chosen writer class: " + type.getWriterClazz(), e);
    }
  }

  @Override
  public void close() throws IOException {
    delegateWriter.close();
  }

  @Override
  public void persist() throws IOException {
    delegateWriter.persist();
  }

  @Override
  public void writeDouble(double d) throws IOException {
    delegateWriter.writeDouble(d);
  }

  @Override
  public void writeInt(int i) throws IOException {
    delegateWriter.writeInt(i);
  }

  @Override
  public void writeUTF(String s) throws IOException {
    delegateWriter.writeUTF(s);
  }

  /**
   * @return The {@link ModelFormatProvider} named after {@code type}, or {@link Optional#empty()}
   *         if none resolves, including when the providers are ambiguous or cannot be looked up.
   */
  private Optional<ModelFormatProvider> format(AlgorithmType type) {
    try {
      return Providers.of(ModelFormatProvider.class).byName(type.getAlgorithmType());
    } catch (ProviderResolutionException e) {
      logger.warn("Using the writer class of {}: {}", type, e.getMessage());
      return Optional.empty();
    }
  }
}
