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

package opennlp.tools.ml.maxent.quasinewton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import opennlp.tools.ml.ArrayMath;
import opennlp.tools.ml.model.DataIndexer;
import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.TrainingParameters;

/**
 * Evaluates {@link NegLogLikelihood negative log-likelihood} and
 * its gradient in parallel.
 * <p>
 * An evaluation first computes the normalizer of every context, in parallel over
 * ranges of contexts. The gradient is then computed in parallel over blocks of a
 * range of outcomes and a range of contexts. A block writes only the section of the
 * gradient that belongs to its outcomes, so the blocks of the first context range
 * share one gradient vector. If there are at most half as many outcomes as threads,
 * the remaining threads take further context ranges; each of these writes a partial
 * gradient that is added to the gradient afterwards. Such partial gradients
 * together hold at most {@code threads * numFeatures} values.
 * <p>
 * Values are identical to those of {@link NegLogLikelihood}. Gradients are identical
 * if no partial gradients are needed and otherwise differ only by rounding; for a
 * given number of threads they are always deterministic.
 * <p>
 * The worker threads are daemon threads, kept between evaluations and ended once
 * they have been idle for a short time, so an instance needs no explicit shutdown.
 *
 * @see Function
 */
public class ParallelNegLogLikelihood extends NegLogLikelihood {

  private static final long IDLE_THREAD_TIMEOUT_SECONDS = 30;
  private static final String THREAD_NAME_PREFIX = "opennlp-qn-worker-";

  private final ThreadPoolExecutor executor;

  // Tasks over disjoint ranges of contexts
  private final List<ContextRangeTask> contextTasks;

  // Tasks over disjoint blocks of an outcome range and a context range
  private final List<GradientBlockTask> gradientTasks;

  // Tasks that add the partial gradients to the gradient, over disjoint index ranges
  private final List<MergeTask> mergeTasks;

  // Gradients of the context ranges after the first, empty if there is only one
  private final double[][] partialGradients;

  // Log of the normalizer of each context at the current point
  private final double[] logNormalizers;

  // Weighted log-likelihood of each context at the current point
  private final double[] contextLogLikelihoods;

  // The point of the running evaluation, published to the tasks by the executor
  private double[] point;

  /**
   * @param indexer The {@link DataIndexer} to use as input provider.
   * @param threads The number of threads to compute with in parallel.
   *                Must be greater than {@code 0}.
   * @throws IllegalArgumentException Thrown if {@code threads} is not positive.
   */
  public ParallelNegLogLikelihood(DataIndexer<TrainingParameters> indexer, int threads) {
    super(indexer);
    ParamChecks.requirePositive(threads, "threads");

    this.logNormalizers = new double[numContexts];
    this.contextLogLikelihoods = new double[numContexts];

    int numContextTasks = Math.min(threads, numContexts);
    this.contextTasks = new ArrayList<>(numContextTasks);
    for (int t = 0; t < numContextTasks; t++) {
      contextTasks.add(new ContextRangeTask(rangeStart(t, numContextTasks, numContexts),
          rangeStart(t + 1, numContextTasks, numContexts)));
    }

    int numOutcomeRanges = Math.max(1, Math.min(threads, numOutcomes));
    int numContextRanges = Math.max(1, Math.min(threads / numOutcomeRanges, numContexts));
    this.partialGradients = new double[numContextRanges - 1][dimension];
    this.gradientTasks = new ArrayList<>(numOutcomeRanges * numContextRanges);
    for (int c = 0; c < numContextRanges; c++) {
      double[] target = c == 0 ? gradient : partialGradients[c - 1];
      for (int r = 0; r < numOutcomeRanges; r++) {
        gradientTasks.add(new GradientBlockTask(
            rangeStart(r, numOutcomeRanges, numOutcomes),
            rangeStart(r + 1, numOutcomeRanges, numOutcomes),
            rangeStart(c, numContextRanges, numContexts),
            rangeStart(c + 1, numContextRanges, numContexts), target));
      }
    }

    int numMergeTasks = partialGradients.length == 0 ? 0 : Math.min(threads, dimension);
    this.mergeTasks = new ArrayList<>(numMergeTasks);
    for (int t = 0; t < numMergeTasks; t++) {
      mergeTasks.add(new MergeTask(rangeStart(t, numMergeTasks, dimension),
          rangeStart(t + 1, numMergeTasks, dimension)));
    }

    int poolSize = Math.max(1, Math.max(numContextTasks,
        Math.max(gradientTasks.size(), numMergeTasks)));
    AtomicInteger threadCount = new AtomicInteger();
    this.executor = new ThreadPoolExecutor(poolSize, poolSize,
        IDLE_THREAD_TIMEOUT_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
        runnable -> {
          Thread thread = new Thread(runnable, THREAD_NAME_PREFIX + threadCount.incrementAndGet());
          thread.setDaemon(true);
          return thread;
        });
    executor.allowCoreThreadTimeOut(true);
  }

  /**
   * Computes the function value for {@code x}.
   *
   * @param x The input.
   * @return Returns the computed negative log-likelihood.
   * @throws IllegalArgumentException Thrown if parameters were invalid.
   */
  @Override
  public double valueAt(double[] x) {

    if (x.length != dimension)
      throw new IllegalArgumentException(
          "x is invalid, its dimension is not equal to domain dimension.");

    point = x;
    runAll(contextTasks);

    double negLogLikelihood = 0;
    for (int ci = 0; ci < numContexts; ci++) {
      negLogLikelihood -= contextLogLikelihoods[ci];
    }
    return negLogLikelihood;
  }

  /**
   * Computes the gradient for {@code x}.
   *
   * @param x The input.
   * @return Returns the computed gradient.
   * @throws IllegalArgumentException Thrown if parameters were invalid.
   */
  @Override
  public double[] gradientAt(double[] x) {

    if (x.length != dimension)
      throw new IllegalArgumentException(
          "x is invalid, its dimension is not equal to the function.");

    point = x;
    runAll(contextTasks);
    runAll(gradientTasks);
    if (!mergeTasks.isEmpty()) {
      runAll(mergeTasks);
    }
    return gradient;
  }

  /**
   * Returns the start of range {@code index} when {@code size} elements are split
   * into {@code ranges} contiguous ranges whose sizes differ by at most one.
   */
  private int rangeStart(int index, int ranges, int size) {
    return (int) ((long) index * size / ranges);
  }

  /**
   * Runs the tasks on the worker threads and waits until all of them are done.
   */
  private void runAll(List<? extends Callable<Void>> tasks) {
    try {
      for (Future<Void> future : executor.invokeAll(tasks)) {
        future.get();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while computing the negative log-likelihood", e);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      if (cause instanceof Error error) {
        throw error;
      }
      throw new IllegalStateException(cause);
    }
  }

  /**
   * Computes the log normalizer and the weighted log-likelihood of each context in a
   * range of contexts.
   */
  private final class ContextRangeTask implements Callable<Void> {

    private final int start;
    private final int end;
    private final double[] scores;

    private ContextRangeTask(int start, int end) {
      this.start = start;
      this.end = end;
      this.scores = new double[numOutcomes];
    }

    @Override
    public Void call() {
      final double[] x = point;
      int ci, oi, ai, vectorIndex;
      double predValue, logSumOfExps;

      for (ci = start; ci < end; ci++) {
        for (oi = 0; oi < numOutcomes; oi++) {
          scores[oi] = 0;
          for (ai = 0; ai < contexts[ci].length; ai++) {
            vectorIndex = indexOf(oi, contexts[ci][ai]);
            predValue = values != null ? values[ci][ai] : 1.0;
            scores[oi] += predValue * x[vectorIndex];
          }
        }

        logSumOfExps = ArrayMath.logSumOfExps(scores);
        logNormalizers[ci] = logSumOfExps;
        contextLogLikelihoods[ci] =
            (scores[outcomeList[ci]] - logSumOfExps) * numTimesEventsSeen[ci];
      }
      return null;
    }
  }

  /**
   * Computes the contribution of a range of contexts to the gradient entries of a
   * range of outcomes and writes it to the section of those outcomes in a target
   * vector. Requires the log normalizers of all contexts at the same point.
   */
  private final class GradientBlockTask implements Callable<Void> {

    private final int outcomeStart;
    private final int outcomeEnd;
    private final int contextStart;
    private final int contextEnd;
    private final double[] target;

    private GradientBlockTask(int outcomeStart, int outcomeEnd, int contextStart,
                              int contextEnd, double[] target) {
      this.outcomeStart = outcomeStart;
      this.outcomeEnd = outcomeEnd;
      this.contextStart = contextStart;
      this.contextEnd = contextEnd;
      this.target = target;
    }

    @Override
    public Void call() {
      final double[] x = point;
      int ci, oi, ai, vectorIndex;
      double predValue, score, expectation;
      int empirical;
      int[] context;

      Arrays.fill(target, indexOf(outcomeStart, 0), indexOf(outcomeEnd, 0), 0);

      for (ci = contextStart; ci < contextEnd; ci++) {
        context = contexts[ci];
        for (oi = outcomeStart; oi < outcomeEnd; oi++) {
          score = 0;
          for (ai = 0; ai < context.length; ai++) {
            vectorIndex = indexOf(oi, context[ai]);
            predValue = values != null ? values[ci][ai] : 1.0;
            score += predValue * x[vectorIndex];
          }

          expectation = StrictMath.exp(score - logNormalizers[ci]);
          empirical = outcomeList[ci] == oi ? 1 : 0;
          for (ai = 0; ai < context.length; ai++) {
            vectorIndex = indexOf(oi, context[ai]);
            predValue = values != null ? values[ci][ai] : 1.0;
            target[vectorIndex] +=
                predValue * (expectation - empirical) * numTimesEventsSeen[ci];
          }
        }
      }
      return null;
    }
  }

  /**
   * Adds the partial gradients, in order, to a range of entries of the gradient.
   */
  private final class MergeTask implements Callable<Void> {

    private final int start;
    private final int end;

    private MergeTask(int start, int end) {
      this.start = start;
      this.end = end;
    }

    @Override
    public Void call() {
      for (double[] partialGradient : partialGradients) {
        for (int i = start; i < end; i++) {
          gradient[i] += partialGradient[i];
        }
      }
      return null;
    }
  }
}
