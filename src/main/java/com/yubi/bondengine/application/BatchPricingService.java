package com.yubi.bondengine.application;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.trace.Sha256;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * High-throughput deterministic parallel batch pricing engine.
 * Parallelism runs across instruments in chunked tasks; futures are gathered strictly in input order.
 */
public class BatchPricingService {

    private final RequestNormaliser normaliser;
    private final PricingService pricingService;
    private final ExecutorService pricingExecutor;
    private final Semaphore batchSemaphore;
    private final int maxBatchSize;
    private final int chunkSize;
    private final Duration batchTimeout;

    public BatchPricingService(
            RequestNormaliser normaliser,
            PricingService pricingService,
            ExecutorService pricingExecutor,
            Semaphore batchSemaphore,
            int maxBatchSize,
            int chunkSize,
            Duration batchTimeout) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.pricingService = Objects.requireNonNull(pricingService, "pricingService");
        this.pricingExecutor = Objects.requireNonNull(pricingExecutor, "pricingExecutor");
        this.batchSemaphore = Objects.requireNonNull(batchSemaphore, "batchSemaphore");
        this.maxBatchSize = maxBatchSize;
        this.chunkSize = Math.max(1, chunkSize);
        this.batchTimeout = Objects.requireNonNull(batchTimeout, "batchTimeout");
    }

    public BatchOutcome priceBatch(List<RequestNormaliser.RawPricingInput> items) {
        if (items == null || items.isEmpty()) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Batch items must not be empty", "items");
        }
        if (items.size() > maxBatchSize) {
            throw new DomainException(
                    ErrorCode.BATCH_TOO_LARGE,
                    "Batch size " + items.size() + " exceeds limit " + maxBatchSize,
                    "items");
        }
        if (!batchSemaphore.tryAcquire()) {
            throw new DomainException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    "Batch execution capacity saturated; retry shortly");
        }

        try {
            return executeAcquired(items);
        } finally {
            batchSemaphore.release();
        }
    }

    public BatchOutcome priceNormalisedBatch(List<PricingRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Batch items must not be empty", "items");
        }
        if (requests.size() > maxBatchSize) {
            throw new DomainException(
                    ErrorCode.BATCH_TOO_LARGE,
                    "Batch size " + requests.size() + " exceeds limit " + maxBatchSize,
                    "items");
        }
        if (!batchSemaphore.tryAcquire()) {
            throw new DomainException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    "Batch execution capacity saturated; retry shortly");
        }

        try {
            int n = requests.size();
            ItemOutcome[] outcomes = new ItemOutcome[n];
            List<Integer> validIndices = new ArrayList<>(n);
            PricingRequest[] normalised = new PricingRequest[n];
            for (int i = 0; i < n; i++) {
                normalised[i] = requests.get(i);
                validIndices.add(i);
            }
            return runValidIndices(outcomes, validIndices, normalised, n);
        } finally {
            batchSemaphore.release();
        }
    }

    private BatchOutcome executeAcquired(List<RequestNormaliser.RawPricingInput> items) {
        int n = items.size();
        ItemOutcome[] outcomes = new ItemOutcome[n];
        PricingRequest[] normalised = new PricingRequest[n];
        List<Integer> validIndices = new ArrayList<>(n);

        for (int i = 0; i < n; i++) {
            try {
                PricingRequest req = normaliser.normalise(items.get(i));
                normalised[i] = req;
                validIndices.add(i);
            } catch (DomainException ex) {
                outcomes[i] = ItemOutcome.failure(i, ex);
            }
        }
        return runValidIndices(outcomes, validIndices, normalised, n);
    }

    private BatchOutcome runValidIndices(
            ItemOutcome[] outcomes,
            List<Integer> validIndices,
            PricingRequest[] normalised,
            int totalCount) {
        // Pre-populate distinct schedules on request thread so chunks share read-only schedules
        for (int idx : validIndices) {
            pricingService.getOrBuildSchedule(normalised[idx].termSheet());
        }

        List<Future<ItemOutcome[]>> futures = new ArrayList<>();
        for (int start = 0; start < validIndices.size(); start += chunkSize) {
            int end = Math.min(validIndices.size(), start + chunkSize);
            List<Integer> chunkIndices = validIndices.subList(start, end);
            Callable<ItemOutcome[]> task = () -> {
                ItemOutcome[] chunkOut = new ItemOutcome[chunkIndices.size()];
                for (int j = 0; j < chunkIndices.size(); j++) {
                    int itemIndex = chunkIndices.get(j);
                    try {
                        PricingService.PricedResult priced = pricingService.priceNormalised(normalised[itemIndex]);
                        chunkOut[j] = ItemOutcome.success(itemIndex, priced);
                    } catch (DomainException ex) {
                        chunkOut[j] = ItemOutcome.failure(itemIndex, ex);
                    }
                }
                return chunkOut;
            };
            futures.add(pricingExecutor.submit(task));
        }

        long deadlineNanos = System.nanoTime() + batchTimeout.toNanos();
        for (Future<ItemOutcome[]> future : futures) {
            long remainingNanos = Math.max(1L, deadlineNanos - System.nanoTime());
            try {
                ItemOutcome[] chunkOut = future.get(remainingNanos, TimeUnit.NANOSECONDS);
                for (ItemOutcome item : chunkOut) {
                    outcomes[item.index()] = item;
                }
            } catch (TimeoutException ex) {
                cancelAll(futures);
                throw new DomainException(ErrorCode.TIMEOUT, "Batch pricing exceeded compute timeout");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                cancelAll(futures);
                throw new DomainException(ErrorCode.TIMEOUT, "Batch pricing interrupted");
            } catch (ExecutionException ex) {
                cancelAll(futures);
                Throwable cause = ex.getCause();
                if (cause instanceof DomainException de) {
                    throw de;
                }
                throw new IllegalStateException("Unexpected batch worker failure", cause);
            }
        }

        int succeeded = 0;
        int failed = 0;
        StringBuilder hashConcat = new StringBuilder(totalCount * 64);
        for (int i = 0; i < totalCount; i++) {
            ItemOutcome item = outcomes[i];
            if (item.error() == null) {
                succeeded++;
                hashConcat.append(item.index())
                        .append(':')
                        .append(item.priced().trace().outputHash())
                        .append('\n');
            } else {
                failed++;
                hashConcat.append(item.index())
                        .append(":ERR:")
                        .append(item.error().code().name())
                        .append('\n');
            }
        }
        String batchHash = Sha256.hex(hashConcat.toString());
        return new BatchOutcome(totalCount, succeeded, failed, Arrays.asList(outcomes), batchHash);
    }

    private static void cancelAll(List<Future<ItemOutcome[]>> futures) {
        for (Future<ItemOutcome[]> f : futures) {
            f.cancel(true);
        }
    }

    public record ItemOutcome(
            int index,
            PricingService.PricedResult priced,
            DomainException error) {

        public static ItemOutcome success(int index, PricingService.PricedResult priced) {
            return new ItemOutcome(index, priced, null);
        }

        public static ItemOutcome failure(int index, DomainException error) {
            return new ItemOutcome(index, null, error);
        }
    }

    public record BatchOutcome(
            int count,
            int succeeded,
            int failed,
            List<ItemOutcome> results,
            String batchHash) {
    }
}
