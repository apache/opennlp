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
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import opennlp.tools.commons.ThreadSafe;
import opennlp.tools.util.ParamChecks;

/**
 * A base implementation of a {@link ClassPathModelFinder} for the detection of
 * OpenNLP models in the classpath. By default, {@link AbstractClassPathModelFinder} will scan for
 * JAR files starting with "opennlp-models-*".
 * <p>
 * This search mask can be adjusted by using the one argument
 * {@link AbstractClassPathModelFinder#AbstractClassPathModelFinder(String) constructor}.
 * <p>
 * Finders that scan with {@link #getMatchingJarEntryURIs(List, String)} or
 * {@link #matchesWildcard(URL, String)}, such as
 * {@link opennlp.tools.models.simple.SimpleClassPathModelFinder} and
 * {@link opennlp.tools.models.dir.DirectoryModelFinder}, accept {@code *} for any run of
 * characters and {@code ?} for one Unicode code point, and match masks against decoded names,
 * including spaces and non-ASCII characters. Other subclasses may apply their own mask rules:
 * {@link opennlp.tools.models.classgraph.ClassgraphModelFinder} follows the wildcard rules of
 * the ClassGraph library.
 * <p>
 * {@link #findModels(boolean)} may be called from several threads. Concurrent first calls scan
 * the classpath once, and every caller receives the complete, unmodifiable set of models.
 * Subclasses must keep {@link #getContext()} and {@link #getMatchingURIs(String, Object)} free
 * of shared mutable state.
 *
 * @see ClassPathModelFinder
 */
@ThreadSafe
public abstract class AbstractClassPathModelFinder implements ClassPathModelFinder {

  protected static final String JAR = "jar";

  private static final Logger logger = LoggerFactory.getLogger(AbstractClassPathModelFinder.class);

  private static final String ANY_RUN = "*";
  private static final String WILDCARD_MUST_NOT_BE_NULL = "wildcard must not be null";
  private static final String URL_MUST_NOT_BE_NULL = "url must not be null";

  private final String jarModelPrefix;
  private final Object scanLock = new Object();
  private volatile Set<ClassPathModelEntry> models;

  /**
   * By default, it scans for {@link #OPENNLP_MODEL_JAR_PREFIX}.
   */
  public AbstractClassPathModelFinder() {
    this(OPENNLP_MODEL_JAR_PREFIX);
  }

  /**
   * @param jarModelPrefix The leafnames of the jars that should be scanned (e.g. "opennlp.jar").
   *                       May contain a wildcard glob ("opennlp-*.jar"). It must not be {@code null}.
   * @throws IllegalArgumentException Thrown if {@code jarModelPrefix} is {@code null}.
   */
  public AbstractClassPathModelFinder(String jarModelPrefix) {
    this.jarModelPrefix = ParamChecks.requireNonNullArg(jarModelPrefix, "jarModelPrefix");
  }

  /**
   * {@inheritDoc}
   *
   * <p>The result is cached; concurrent first calls scan the classpath once. The returned set
   * is unmodifiable and does not change when the cache is reloaded.</p>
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
        found = scanModels();
        this.models = found;
      }
      return found;
    }
  }

  /**
   * Scans the classpath for models and pairs each model with the {@code model.properties} of
   * its jar.
   *
   * @return The unmodifiable set of model entries. It may be empty.
   */
  private Set<ClassPathModelEntry> scanModels() {
    final List<URI> classpathModels = getMatchingURIs("*.bin", getContext());
    final List<URI> classPathProperties = getMatchingURIs("model.properties", getContext());

    final Map<URI, URI> propertiesOfModel = new LinkedHashMap<>();
    final Map<URI, Integer> modelsPerProperties = new HashMap<>();
    for (URI model : classpathModels) {
      URI m = null;
      for (URI prop : classPathProperties) {
        if (jarPathsMatch(model, prop)) {
          m = prop;
          break;
        }
      }
      propertiesOfModel.put(model, m);
      if (m != null) {
        modelsPerProperties.merge(m, 1, Integer::sum);
      }
    }

    final Set<ClassPathModelEntry> found = new HashSet<>();
    for (Map.Entry<URI, URI> e : propertiesOfModel.entrySet()) {
      URI m = e.getValue();
      // A model.properties shared by several models, e.g. the one left in a shaded jar,
      // only describes the model it names. The others get their metadata from their manifest.
      if (m != null && modelsPerProperties.get(m) > 1
          && !ClassPathModelLoader.fileName(e.getKey()).equals(readModelName(m))) {
        m = null;
      }
      found.add(new ClassPathModelEntry(e.getKey(), Optional.ofNullable(m)));
    }
    return Collections.unmodifiableSet(found);
  }

  private static String readModelName(URI properties) {
    final Properties p = new Properties();
    try (InputStream in = ModelResources.open(properties)) {
      p.load(in);
    } catch (IOException e) {
      logger.warn("Cannot read {}.", properties, e);
      return null;
    }
    return p.getProperty("model.name");
  }

  /**
   * @apiNote Subclasses can implement this method to provide additional context to
   * {@link AbstractClassPathModelFinder#getMatchingURIs(String, Object)}.
   *
   * @return A context information object. May be {@code null}.
   */
  protected abstract Object getContext();

  /**
   * Retrieve matching classpath {@link URI URIs} for the given {@code wildcardPattern}.
   *
   * @param wildcardPattern The pattern to use for scanning. Must not be {@code null}.
   * @param context         An object holding context information. It might be {@code null}.
   * @return A list of matching classpath URIs.
   */
  protected abstract List<URI> getMatchingURIs(String wildcardPattern, Object context);

  protected boolean jarPathsMatch(URI uri1, URI uri2) {
    final String[] parts1 = parseJarURI(uri1);
    final String[] parts2 = parseJarURI(uri2);

    if (parts1 == null || parts2 == null) {
      return false;
    }

    return parts1[0].equals(parts2[0]);
  }

  protected String[] parseJarURI(URI uri) {
    if (JAR.equals(uri.getScheme())) {
      final String ssp = uri.getSchemeSpecificPart();
      final int separatorIndex = ssp.indexOf("!/");
      if (separatorIndex > 0) {
        final String jarFileUri = ssp.substring(0, separatorIndex);
        final String entryPath = ssp.substring(separatorIndex + 2);
        return new String[] {jarFileUri, entryPath};
      }
    }
    return null;
  }

  protected String getJarModelPrefix() {
    return jarModelPrefix;
  }

  /**
   * Returns the entries of every jar in {@code candidates} whose decoded file part matches
   * {@code *} followed by the {@link #getJarModelPrefix() jar model prefix}, keeping only the
   * entries whose decoded file part matches {@code *} followed by {@code wildcardPattern}.
   * Both masks follow the rules of {@link #matchesWildcard(URL, String)}. A jar that cannot
   * be read is logged and skipped.
   *
   * @param candidates The {@link URL URLs} to check against the jar model prefix.
   *                   Must not be {@code null}.
   * @param wildcardPattern The mask for jar entries. If {@code null}, nothing matches.
   * @return The matching jar entry {@link URI URIs} in scan order. It may be empty.
   * @throws IllegalArgumentException Thrown if {@code candidates} is {@code null}.
   */
  protected final List<URI> getMatchingJarEntryURIs(List<URL> candidates, String wildcardPattern) {
    ParamChecks.requireNonNullArg(candidates, "candidates");
    final List<URI> matches = new ArrayList<>();
    if (wildcardPattern == null) {
      return matches;
    }

    final boolean isWindows = isWindows();
    final String jarWildcard = ANY_RUN + getJarModelPrefix();
    final String fileWildcard = ANY_RUN + wildcardPattern;
    for (URL url : candidates) {
      if (matchesWildcard(url, jarWildcard)) {
        try {
          for (URI u : getURIsFromJar(url, isWindows)) {
            if (matchesWildcard(u.toURL(), fileWildcard)) {
              matches.add(u);
            }
          }
        } catch (IOException e) {
          logger.warn("Cannot read content of {}.", url, e);
        }
      }
    }
    return matches;
  }

  /**
   * Checks whether the decoded file part of {@code url} matches {@code wildcard} from start
   * to end, where {@code *} stands for any run of characters, {@code ?} for exactly one
   * Unicode code point, and every other character for itself. URI percent escapes are
   * decoded once; literal plus signs remain plus signs. A {@code url} that is not a valid
   * URI, such as one with an unescaped space, is matched on {@link URL#getFile()} as is.
   *
   * @param url The {@link URL} whose decoded file part is tested.
   *            Must not be {@code null}.
   * @param wildcard The wildcard expression. Must not be {@code null}.
   * @return {@code true} if the file part matches, {@code false} otherwise.
   * @throws IllegalArgumentException Thrown if {@code url} or {@code wildcard} is {@code null}.
   */
  protected final boolean matchesWildcard(URL url, String wildcard) {
    if (url == null) {
      throw new IllegalArgumentException(URL_MUST_NOT_BE_NULL);
    }
    if (wildcard == null) {
      throw new IllegalArgumentException(WILDCARD_MUST_NOT_BE_NULL);
    }
    String filePart;
    try {
      final URI uri = url.toURI();
      filePart = uri.isOpaque() ? uri.getSchemeSpecificPart()
          : uri.getPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getQuery());
    } catch (URISyntaxException e) {
      filePart = url.getFile();
    }
    return WildcardMatcher.matches(wildcard, filePart);
  }

  /**
   * Converts a {@code location} in String form to a {@link URL}.
   *
   * @param location The resource path and/or reference.
   * @return The converted {@link URL} form.
   * @throws IOException Thrown if IO errors occurred during conversion
   */
  protected static URL toURL(String location) throws IOException {
    try {
      return new URI(location).toURL();
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
  }

  /**
   * Lists the {@code jar:} {@link URI URIs} of all non-directory entries in the jar file at
   * {@code fileUrl}. Entry paths come back URI-escaped, so names with spaces or non-ASCII
   * characters yield valid URIs. An entry whose name cannot be converted to a URI is skipped.
   *
   * @param fileUrl The {@link URL} of the jar file.
   * @param isWindows {@code true} to turn back slashes in {@code fileUrl} into forward slashes.
   * @return The entry {@link URI URIs} in jar order. It may be empty.
   * @throws IOException Thrown if the jar file cannot be opened or read.
   */
  protected List<URI> getURIsFromJar(URL fileUrl, boolean isWindows) throws IOException {
    final List<URI> uris = new ArrayList<>();
    final String location = JAR + ":" +
        (isWindows ? fileUrl.toString().replace("\\", "/")
            : fileUrl.toString()) + "!/";
    final URL jarUrl = toURL(location);
    final JarURLConnection jarConnection = (JarURLConnection) jarUrl.openConnection();
    try (JarFile jarFile = jarConnection.getJarFile()) {
      final Enumeration<JarEntry> entries = jarFile.entries();
      while (entries.hasMoreElements()) {
        final JarEntry entry = entries.nextElement();
        if (!entry.isDirectory()) {
          try {
            final String entryPath = new URI(null, null, "/" + entry.getName(), null).getRawPath();
            uris.add(new URI(jarUrl + entryPath.substring(1)));
          } catch (URISyntaxException ignored) {
            //if we cannot convert to URI here, we ignore that entry.
          }
        }
      }
    }

    return uris;
  }

  protected boolean isWindows() {
    return System.getProperty("os.name", "unknown").toLowerCase(Locale.ROOT).contains("win");
  }

}
