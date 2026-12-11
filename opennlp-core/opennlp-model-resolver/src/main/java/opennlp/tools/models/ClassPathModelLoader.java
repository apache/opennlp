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
package opennlp.tools.models;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.util.model.BaseModel;

/**
 * Responsible for loading OpenNLP models from the classpath via {@link ClassPathModelEntry entries}.
 * If models could be loaded successfully, those are provided as {@link ClassPathModel model references}
 * or as instances of the specified {@link ModelType}.
 * <p>
 * The metadata of a model, i.e. its {@code model.name} and {@code model.language}, are taken from the
 * properties of its {@link ClassPathModelEntry entry}:
 * <ul>
 *   <li>a {@link IndexModelFinder#MODEL_INDEX model index}, if it lists the model, or</li>
 *   <li>a {@code model.properties} file, if it describes this model, that is if its {@code model.name}
 *   is the file name of the model.</li>
 * </ul>
 * Otherwise, for example if several model jars without an index were merged into one shaded jar and only
 * one {@code model.properties} is left, the file name of the model is used as {@code model.name} and the
 * language is read from the {@code manifest.properties} inside the model. Only this entry is read from the
 * model, not the whole model.
 *
 * @see ClassPathModel
 * @see ClassPathModelEntry
 */
public class ClassPathModelLoader {

  private static final Logger logger = LoggerFactory.getLogger(ClassPathModelLoader.class);

  private static final String MODEL_NAME = "model.name";
  private static final String MODEL_LANGUAGE = "model.language";
  private static final String MANIFEST_ENTRY = "manifest.properties";
  private static final String MANIFEST_LANGUAGE = "Language";
  // a manifest holds a few hundred bytes; larger entries are not read into memory
  private static final int MAX_MANIFEST_BYTES = 1024 * 1024;

  /**
   * Loads a {@link ClassPathModel} from a {@link ClassPathModelEntry}
   *
   * @param entry A valid {@link ClassPathModelEntry}, it must not be {@code null}.
   *              Moreover, it is validated that the {@link ClassPathModelEntry#model() binary data}
   *              and {@link ClassPathModelEntry#properties() meta-data} are not {@code null}.
   * @return A {@link ClassPathModel} containing the model resources. Its properties are empty if no
   *         metadata could be found for the model.
   * @throws IOException Thrown if something went wrong during reading resources from the classpath.
   */
  public ClassPathModel load(ClassPathModelEntry entry) throws IOException {
    final Properties properties = readMetadata(entry);
    return new ClassPathModel(properties != null ? properties : new Properties(), readModel(entry));
  }

  /**
   * Reads the metadata of a model without reading the model itself.
   *
   * @param entry A valid {@link ClassPathModelEntry}, it must not be {@code null}.
   * @return The entries of the model index of {@code entry} for its model, or the
   *         {@code model.properties} of {@code entry} if they describe its model. Otherwise
   *         {@code model.name} and, if the model has one, {@code model.language} taken from the
   *         {@code manifest.properties} inside the model. {@code null} if the model has no manifest,
   *         i.e. it is not an OpenNLP model.
   * @throws IOException Thrown if something went wrong during reading resources from the classpath.
   */
  Properties readMetadata(ClassPathModelEntry entry) throws IOException {
    Objects.requireNonNull(entry, "entry must not be null");
    Objects.requireNonNull(entry.properties(), "entry.properties() must not be null");
    Objects.requireNonNull(entry.model(), "entry.model() must not be null");

    final String fileName = fileName(entry.model());
    if (entry.properties().isPresent() && ModelIndex.isIndex(entry.properties().get())) {
      final URI index = entry.properties().get();
      final String path = ModelIndex.relativePath(index, entry.model());
      final Properties metadata = path != null ? ModelIndex.metadata(ModelIndex.read(index), path) : null;
      if (metadata != null) {
        return metadata;
      }
      logger.debug("{} does not list {}; reading the manifest of the model instead.", index, entry.model());
    } else if (entry.properties().isPresent()) {
      final Properties properties = new Properties();
      try (InputStream inputStream = new BufferedInputStream(entry.properties().get().toURL().openStream())) {
        properties.load(inputStream);
      }
      final String name = properties.getProperty(MODEL_NAME);
      if (name == null || name.equals(fileName)) {
        return properties;
      }
      logger.debug("{} describes {}, not {}; reading the manifest of the model instead.",
          entry.properties().get(), name, entry.model());
    }
    return readManifest(entry.model(), fileName);
  }

  private static Properties readManifest(URI model, String fileName) throws IOException {
    try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(model.toURL().openStream()))) {
      ZipEntry zipEntry;
      while ((zipEntry = zip.getNextEntry()) != null) {
        if (MANIFEST_ENTRY.equals(zipEntry.getName())) {
          final byte[] bytes = zip.readNBytes(MAX_MANIFEST_BYTES + 1);
          if (bytes.length > MAX_MANIFEST_BYTES) {
            throw new IOException("The " + MANIFEST_ENTRY + " of " + model + " is larger than "
                + MAX_MANIFEST_BYTES + " bytes.");
          }
          final Properties manifest = new Properties();
          manifest.load(new ByteArrayInputStream(bytes));

          final Properties properties = new Properties();
          properties.setProperty(MODEL_NAME, fileName);
          final String language = manifest.getProperty(MANIFEST_LANGUAGE);
          if (language != null) {
            properties.setProperty(MODEL_LANGUAGE, language);
          }
          return properties;
        }
      }
    }
    return null;
  }

  private static byte[] readModel(ClassPathModelEntry entry) throws IOException {
    try (InputStream inputStream = entry.model().toURL().openStream()) {
      return inputStream.readAllBytes();
    }
  }

  /**
   * @param uri A {@link URI} of a file or of an entry in a jar, e.g. {@code jar:file:/app.jar!/en-pos.bin}.
   * @return The part of the decoded path after the last {@code '/'}.
   */
  static String fileName(URI uri) {
    final String path = uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath();
    if (path == null) {
      return "";
    }
    return path.substring(path.lastIndexOf('/') + 1);
  }

  /**
   * Restores a {@link T model} among a set {@link ClassPathModelEntry classpath entries}
   * according to the specified parameters {@code lang} and {@code type}.
   *
   * @param classPathEntries A non-empty set of {@link ClassPathModelEntry candidates} to find a matching
   *                         model in. Must not be {@code null}. If it is empty, the result will
   *                         be {@code null}.
   * @param lang      The language code of the requested model. If {@code null} or empty,
   *                  the result will be {@code null} as well.
   * @param type      The {@link ModelType} to select the model variant. It must not be {@code null}.
   * @param modelType The class of model type parameter {@link T} to create an instance of.
   *
   * @return An model instance of type {@link T}, or {@code null} if no match was found
   *         for the specified parameters.
   *         
   * @throws IllegalArgumentException Thrown if parameters were invalid.
   * @throws ClassPathLoaderException Thrown if {@link T} could not be instantiated correctly.
   * @throws IOException Thrown if something went wrong during reading resources from the classpath.
   */
  <T extends BaseModel> T load(Set<ClassPathModelEntry> classPathEntries, String lang,
                               ModelType type, Class<T> modelType) throws IOException {
    if (type == null) {
      throw new IllegalArgumentException("ModelType must not be null.");
    }
    return load(classPathEntries, lang, type.getName(), modelType);
  }

  /**
   * Restores a {@link T model} among a set {@link ClassPathModelEntry classpath entries}
   * according to the specified parameters {@code lang} and {@code type}.
   *
   * @param classPathEntries A non-empty set of {@link ClassPathModelEntry candidates} to find a matching
   *                         model in. Must not be {@code null}. If it is empty, the result will
   *                         be {@code null}.
   * @param lang      The language code of the requested model.  If {@code null} or empty,
   *                  the result will be {@code null} as well.
   * @param type      The type string to narrow down the model variant. Note: Custom naming patterns
   *                  can be applied here, as the {@code type} fragment will be used for a 'contains'
   *                  check internally.
   * @param modelType The class of model type parameter {@link T} to create an instance of.
   *                  It must not be {@code null}.
   *
   * @return An model instance of type {@link T}, or {@code null} if no match was found
   *         for the specified parameters.
   *         
   * @throws IllegalArgumentException Thrown if parameters were invalid.
   * @throws ClassPathLoaderException Thrown if {@link T} could not be instantiated correctly.
   * @throws IOException Thrown if something went wrong during reading resources from the classpath.
   */
  <T extends BaseModel> T load(Set<ClassPathModelEntry> classPathEntries, String lang,
                               String type, Class<T> modelType) throws IOException {
    if (classPathEntries == null) {
      throw new IllegalArgumentException("The provided ClassPath entries must not be null!");
    }
    if (lang == null || lang.isBlank()) {
      throw new IllegalArgumentException("The provided language must not be null and not be empty!");
    }
    if (type == null) {
      throw new IllegalArgumentException("The provided ModelType must not be null!");
    }
    T result = null;
    if (classPathEntries.isEmpty()) {
      return result;
    }
    try {
      for (ClassPathModelEntry entry : classPathEntries) {
        final Properties metadata = readMetadata(entry);
        if (metadata == null) {
          continue;
        }
        // the getters apply the same defaults as for a fully loaded model
        final ClassPathModel candidate = new ClassPathModel(metadata, null);
        if (candidate.getModelLanguage().equals(lang) && candidate.getModelName().contains(type)) {
          // only the matching model is read completely
          try (InputStream is = new BufferedInputStream(new ByteArrayInputStream(readModel(entry)))) {
            result = modelType.getConstructor(InputStream.class).newInstance(is);
            break; // found a match
          }
        }
      }
    } catch (InstantiationException | IllegalAccessException |
             InvocationTargetException | NoSuchMethodException e) {
      throw new ClassPathLoaderException(e);
    }
    return result;
  }
}
