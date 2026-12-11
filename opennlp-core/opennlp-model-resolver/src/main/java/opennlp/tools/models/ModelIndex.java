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
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * The model index of a model jar, a properties file at {@value #PATH}.
 * <p>
 * For each model, it holds entries whose keys start with the path of the model relative to the root
 * of the jar, followed by {@code .language}, {@code .version}, {@code .sha256} and, optionally,
 * {@code .name} for a model name other than the file name, e.g.
 * <pre>{@code
 * opennlp-en-ud-ewt-sentence-1.3-2.5.4.bin.language=en
 * opennlp-en-ud-ewt-sentence-1.3-2.5.4.bin.version=2.5.4
 * opennlp-en-ud-ewt-sentence-1.3-2.5.4.bin.sha256=4de58d12...
 * }</pre>
 * A model is listed if it has a {@code .language} entry. As the keys differ per model, the indexes of
 * several jars can be concatenated into one, as it happens when jars are shaded into one jar.
 */
final class ModelIndex {

  /**
   * The path of the model index in a jar.
   */
  static final String PATH = "META-INF/opennlp/models.properties";

  private static final String NAME = ".name";
  private static final String LANGUAGE = ".language";
  private static final String VERSION = ".version";
  private static final String SHA256 = ".sha256";

  private ModelIndex() {
  }

  /**
   * @param uri A {@link URI}. It must not be {@code null}.
   * @return {@code true} if {@code uri} refers to a model index.
   */
  static boolean isIndex(URI uri) {
    return uri.toString().endsWith("/" + PATH);
  }

  /**
   * @param index The {@link URI} of a model index. It must not be {@code null}.
   * @return The content of the model index.
   * @throws IOException Thrown if the index could not be read.
   */
  static Properties read(URI index) throws IOException {
    final Properties properties = new Properties();
    try (InputStream in = new BufferedInputStream(ModelResources.open(index))) {
      properties.load(in);
    }
    return properties;
  }

  /**
   * @param index The content of a model index. It must not be {@code null}.
   * @return The paths of the models listed in {@code index}, in their natural order.
   */
  static Set<String> models(Properties index) {
    final Set<String> models = new TreeSet<>();
    for (String key : index.stringPropertyNames()) {
      if (key.endsWith(LANGUAGE) && key.length() > LANGUAGE.length()) {
        models.add(key.substring(0, key.length() - LANGUAGE.length()));
      }
    }
    return models;
  }

  /**
   * @param index The {@link URI} of a model index. It must not be {@code null}.
   * @param model The path of a model relative to the root of the jar, as listed in the index.
   * @return The {@link URI} of the model.
   * @throws URISyntaxException Thrown if {@code model} cannot be part of a {@link URI}.
   */
  static URI resolve(URI index, String model) throws URISyntaxException {
    final String rawPath = new URI(null, null, "/" + model, null).getRawPath();
    return new URI(root(index) + rawPath.substring(1));
  }

  /**
   * @param index The {@link URI} of a model index. It must not be {@code null}.
   * @param model The {@link URI} of a model. It must not be {@code null}.
   * @return The path of {@code model} relative to the root of the jar of {@code index}, or {@code null}
   *         if {@code model} is not in that jar.
   */
  static String relativePath(URI index, URI model) {
    final String root = root(index);
    final String uri = model.toString();
    if (!uri.startsWith(root)) {
      return null;
    }
    try {
      return new URI(uri.substring(root.length())).getPath();
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /**
   * @param index The content of a model index. It must not be {@code null}.
   * @param model The path of a model relative to the root of the jar.
   * @return The metadata of {@code model} with the keys of a {@code model.properties} file, or
   *         {@code null} if {@code index} does not list {@code model}.
   */
  static Properties metadata(Properties index, String model) {
    final String language = index.getProperty(model + LANGUAGE);
    if (language == null) {
      return null;
    }
    final Properties metadata = new Properties();
    metadata.setProperty("model.name",
        index.getProperty(model + NAME, model.substring(model.lastIndexOf('/') + 1)));
    metadata.setProperty("model.language", language);
    final String version = index.getProperty(model + VERSION);
    if (version != null) {
      metadata.setProperty("model.version", version);
    }
    final String sha256 = index.getProperty(model + SHA256);
    if (sha256 != null) {
      metadata.setProperty("model.sha256", sha256);
    }
    return metadata;
  }

  private static String root(URI index) {
    final String uri = index.toString();
    return uri.substring(0, uri.length() - PATH.length());
  }
}
