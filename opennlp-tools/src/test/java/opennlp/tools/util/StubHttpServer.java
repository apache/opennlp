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

package opennlp.tools.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A scripted HTTP server on a loopback socket. Each registered route writes a raw
 * response, for example a stalled body for timeout tests.
 */
final class StubHttpServer implements AutoCloseable {

  /** Writes a raw HTTP response to the connected client. */
  @FunctionalInterface
  interface Responder {

    /**
     * Writes the raw response bytes for one request.
     *
     * @param out The response stream.
     * @throws IOException Thrown if writing fails.
     */
    void respond(OutputStream out) throws IOException;
  }

  private final ServerSocket socket;
  private final Map<String, Responder> routes = new ConcurrentHashMap<>();
  private final List<Socket> connections = new ArrayList<>();

  StubHttpServer() throws IOException {
    socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    final Thread acceptor = new Thread(this::acceptLoop, "stub-http-acceptor");
    acceptor.setDaemon(true);
    acceptor.start();
  }

  /**
   * Registers the responder serving the given absolute request path.
   *
   * @param path The absolute request path, starting with {@code /}.
   * @param responder The script producing the raw response.
   */
  void route(String path, Responder responder) {
    routes.put(path, responder);
  }

  /**
   * Builds the http URI of the given absolute path on this server.
   *
   * @param path The absolute request path, starting with {@code /}.
   * @return The URI. Never {@code null}.
   */
  URI uri(String path) {
    return URI.create("http://127.0.0.1:" + socket.getLocalPort() + path);
  }

  /**
   * Writes the HTTP/1.0 status line followed by the given lines, each terminated by
   * CRLF.
   *
   * @param out The response stream.
   * @param status The status line content after the protocol, such as {@code 200 OK}.
   * @param lines Header lines, then an empty string separator, then optional body
   *              text, each written with a trailing CRLF.
   * @throws IOException Thrown if writing fails.
   */
  static void head(OutputStream out, String status, String... lines) throws IOException {
    final StringBuilder response = new StringBuilder("HTTP/1.0 ").append(status).append("\r\n");
    for (final String line : lines) {
      response.append(line).append("\r\n");
    }
    out.write(response.toString().getBytes(StandardCharsets.US_ASCII));
    out.flush();
  }

  /**
   * Writes a complete 200 response carrying the given body with its exact length.
   *
   * @param out The response stream.
   * @param body The response body bytes.
   * @throws IOException Thrown if writing fails.
   */
  static void ok(OutputStream out, byte[] body) throws IOException {
    head(out, "200 OK", "Content-Length: " + body.length, "");
    out.write(body);
    out.flush();
  }

  private void acceptLoop() {
    while (!socket.isClosed()) {
      final Socket connection;
      try {
        connection = socket.accept();
      } catch (IOException e) {
        return;
      }
      synchronized (connections) {
        connections.add(connection);
      }
      final Thread handler = new Thread(() -> handle(connection), "stub-http-handler");
      handler.setDaemon(true);
      handler.start();
    }
  }

  private void handle(Socket connection) {
    try (connection) {
      final String path = readRequestPath(connection.getInputStream());
      final Responder responder = routes.get(path);
      if (responder == null) {
        head(connection.getOutputStream(), "404 Not Found", "Content-Length: 0", "");
        return;
      }
      responder.respond(connection.getOutputStream());
    } catch (IOException e) {
      // The client hung up or the server is shutting down; both are test-normal.
    }
  }

  private static String readRequestPath(InputStream in) throws IOException {
    final ByteArrayOutputStream headBytes = new ByteArrayOutputStream();
    int last4 = 0;
    int b;
    while ((b = in.read()) >= 0) {
      headBytes.write(b);
      last4 = (last4 << 8) | b;
      if (last4 == 0x0D0A0D0A) {
        break;
      }
    }
    final String head = headBytes.toString(StandardCharsets.US_ASCII);
    final int firstLineEnd = head.indexOf("\r\n");
    final String requestLine = firstLineEnd < 0 ? head : head.substring(0, firstLineEnd);
    final String[] parts = requestLine.split(" ");
    if (parts.length < 2) {
      throw new IOException("malformed request line: " + requestLine);
    }
    return parts[1];
  }

  @Override
  public void close() throws IOException {
    socket.close();
    synchronized (connections) {
      for (final Socket connection : connections) {
        connection.close();
      }
    }
  }
}
