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

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;

/**
 * Opens model resources, e.g. entries of model jars.
 */
final class ModelResources {

  private ModelResources() {
  }

  /**
   * Opens {@code uri} without the cache of {@link java.net.JarURLConnection}: the jar file of a
   * {@code jar:} URI is closed with the returned stream, instead of staying open, which would lock
   * the file on Windows.
   *
   * @param uri The {@link URI} of the resource. It must not be {@code null}.
   * @return An {@link InputStream} of the resource. The caller must close it.
   * @throws IOException Thrown if the resource cannot be opened.
   */
  static InputStream open(URI uri) throws IOException {
    final URLConnection connection = uri.toURL().openConnection();
    connection.setUseCaches(false);
    return connection.getInputStream();
  }
}
