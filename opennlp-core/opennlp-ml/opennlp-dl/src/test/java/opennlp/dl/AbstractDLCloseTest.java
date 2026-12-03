/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.dl;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import opennlp.dl.vectors.TinyVectorModels;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link AbstractDL#close()} does not free the ONNX session while inference is
 * running, using the bundled tiny model.
 */
class AbstractDLCloseTest {

  private static final long TIMEOUT_SECONDS = 10;

  @TempDir
  Path dir;

  @Test
  void closeWaitsForRunningInference() throws Exception {
    final TinyDL dl = tinyDL();
    final CountDownLatch running = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    final ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      final Future<float[]> inference = executor.submit(() -> dl.run(running, release));
      assertTrue(running.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

      final Future<?> closing = executor.submit(() -> {
        dl.close();
        return null;
      });
      // close() must wait while the run holds the session.
      assertThrows(TimeoutException.class, () -> closing.get(500, TimeUnit.MILLISECONDS));
      assertFalse(closing.isDone());

      release.countDown();
      // The run completes on the open session: the id of "hello" is 4, times W = [0.5, -1, 2].
      assertArrayEquals(new float[] {2f, -4f, 8f}, inference.get(TIMEOUT_SECONDS, TimeUnit.SECONDS),
          TinyVectorModels.DELTA);
      closing.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } finally {
      release.countDown();
      executor.shutdownNow();
    }

    final IllegalStateException e = assertThrows(IllegalStateException.class,
        () -> dl.run(new CountDownLatch(1), new CountDownLatch(0)));
    assertEquals("The ONNX session is closed.", e.getMessage());
  }

  @Test
  void inferenceAfterCloseFails() throws Exception {
    final TinyDL dl = tinyDL();
    dl.close();
    // A second close is still a no-op.
    dl.close();

    assertThrows(IllegalStateException.class,
        () -> dl.run(new CountDownLatch(1), new CountDownLatch(0)));
  }

  private TinyDL tinyDL() throws IOException, OrtException {
    return new TinyDL(TinyVectorModels.model(dir, TinyVectorModels.TINY_VECTORS),
        TinyVectorModels.vocab(dir));
  }

  /**
   * Runs the tiny model through {@link AbstractDL#withSession(SessionCall)}, and can hold the
   * session until a latch is released.
   */
  private static final class TinyDL extends AbstractDL {

    TinyDL(final File model, final File vocab) throws IOException, OrtException {
      super(model, vocab, new OrtSession.SessionOptions(), true);
    }

    /**
     * Runs the model on {@code [CLS] hello [SEP]} and returns the vector of {@code hello}.
     *
     * @param running Counted down once the session is held.
     * @param release Awaited before the model runs.
     */
    float[] run(final CountDownLatch running, final CountDownLatch release) throws OrtException {
      return withSession(session -> {
        running.countDown();
        try {
          assertTrue(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(e);
        }
        final long[][] ids = {{7, 4, 3}};
        final long[][] ones = {{1, 1, 1}};
        final long[][] zeros = {{0, 0, 0}};
        try (OnnxTensor idTensor = OnnxTensor.createTensor(env, ids);
             OnnxTensor maskTensor = OnnxTensor.createTensor(env, ones);
             OnnxTensor typeTensor = OnnxTensor.createTensor(env, zeros);
             OrtSession.Result result = session.run(Map.of(INPUT_IDS, idTensor,
                 ATTENTION_MASK, maskTensor, TOKEN_TYPE_IDS, typeTensor))) {
          return ((float[][][]) result.get(0).getValue())[0][1];
        }
      });
    }
  }
}
