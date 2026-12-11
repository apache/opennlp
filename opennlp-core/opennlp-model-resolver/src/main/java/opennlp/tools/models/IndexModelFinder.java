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
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.commons.ThreadSafe;

/**
 * Finds models via the model indexes at {@value #MODEL_INDEX}, without scanning the classpath.
 * <p>
 * Every model jar lists its models in such an index. The indexes are looked up with
 * {@link ClassLoader#getResources(String)}, so this works in any environment that can load resources,
 * and in shaded jars, if the indexes of all model jars are appended into one, e.g. with
 * {@code org.apache.maven.plugins.shade.resource.AppendingTransformer}.
 * <p>
 * An optional fallback finder finds models without an index, e.g. in model jars built before the
 * index was introduced. Its models are added to the models of the indexes, unless an index lists
 * the same model.
 * <p>
 * The result is cached; concurrent first calls look up the indexes once.
 *
 * @see ModelIndex
 */
@ThreadSafe
public class IndexModelFinder implements ClassPathModelFinder {

  /**
   * The path of the model index in a model jar.
   */
  public static final String MODEL_INDEX = ModelIndex.PATH;

  private static final Logger logger = LoggerFactory.getLogger(IndexModelFinder.class);

  private final ClassLoader classLoader;
  private final ClassPathModelFinder fallback;
  private final Object scanLock = new Object();
  private volatile Set<ClassPathModelEntry> models;

  /**
   * Instantiates an {@link IndexModelFinder} that uses the context class loader of the calling thread
   * and has no fallback.
   */
  public IndexModelFinder() {
    this(null, null);
  }

  /**
   * Instantiates an {@link IndexModelFinder} that uses the context class loader of the calling thread.
   *
   * @param fallback The {@link ClassPathModelFinder} for models without an index. May be {@code null}.
   */
  public IndexModelFinder(ClassPathModelFinder fallback) {
    this(null, fallback);
  }

  /**
   * @param classLoader The {@link ClassLoader} to look up the indexes with. If {@code null}, the context
   *                    class loader of the calling thread is used.
   * @param fallback    The {@link ClassPathModelFinder} for models without an index. May be {@code null}.
   */
  public IndexModelFinder(ClassLoader classLoader, ClassPathModelFinder fallback) {
    this.classLoader = classLoader;
    this.fallback = fallback;
  }

  /**
   * {@inheritDoc}
   *
   * <p>The returned set is unmodifiable. It contains the models of the indexes first, then the
   * models of the fallback finder. Each model entry of an index refers to that index as its
   * {@link ClassPathModelEntry#properties() properties}.</p>
   */
  @Override
  public Set<ClassPathModelEntry> findModels(boolean reloadCache) {
    Set<ClassPathModelEntry> found = this.models;
    if (found != null && !reloadCache) {
      return found;
    }
    synchronized (scanLock) {
      found = this.models;
      if (found == null || reloadCache) {
        found = lookUpModels(reloadCache);
        this.models = found;
      }
      return found;
    }
  }

  private Set<ClassPathModelEntry> lookUpModels(boolean reloadCache) {
    final Map<String, ClassPathModelEntry> found = new LinkedHashMap<>();
    for (URI index : findIndexes()) {
      final Properties content;
      try {
        content = ModelIndex.read(index);
      } catch (IOException e) {
        logger.warn("Cannot read the model index {}.", index, e);
        continue;
      }
      for (String model : ModelIndex.models(content)) {
        final URI uri;
        try {
          uri = ModelIndex.resolve(index, model);
        } catch (URISyntaxException e) {
          logger.warn("The model index {} lists {}, which is not a valid path.", index, model);
          continue;
        }
        if (!exists(uri)) {
          logger.warn("The model index {} lists {}, but {} does not exist.", index, model, uri);
          continue;
        }
        found.putIfAbsent(uri.toString(), new ClassPathModelEntry(uri, Optional.of(index)));
      }
    }
    if (fallback != null) {
      for (ClassPathModelEntry entry : fallback.findModels(reloadCache)) {
        found.putIfAbsent(entry.model().toString(), entry);
      }
    }
    return Collections.unmodifiableSet(new LinkedHashSet<>(found.values()));
  }

  private Set<URI> findIndexes() {
    final Set<URI> indexes = new LinkedHashSet<>();
    final ClassLoader cl = getClassLoader();
    if (cl == null) {
      return indexes;
    }
    try {
      final Enumeration<URL> urls = cl.getResources(MODEL_INDEX);
      while (urls.hasMoreElements()) {
        final URL url = urls.nextElement();
        try {
          indexes.add(url.toURI());
        } catch (URISyntaxException e) {
          logger.warn("Cannot convert {} to a URI, ignoring this model index.", url, e);
        }
      }
    } catch (IOException e) {
      logger.warn("Cannot look up the model indexes {}.", MODEL_INDEX, e);
    }
    return indexes;
  }

  private ClassLoader getClassLoader() {
    if (classLoader != null) {
      return classLoader;
    }
    final ClassLoader context = Thread.currentThread().getContextClassLoader();
    return context != null ? context : IndexModelFinder.class.getClassLoader();
  }

  private static boolean exists(URI uri) {
    try (InputStream ignored = ModelResources.open(uri)) {
      return true;
    } catch (IOException | IllegalArgumentException e) {
      return false;
    }
  }
}
