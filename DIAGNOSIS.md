# Nsawam Cannery – Batch Job Diagnosis

## 1. Purpose and approach

I reviewed `BatchTally.java` and `data/EXPECTED.txt` before changing the implementation. I then ran the original program's stress harness to establish a before-fix baseline. This diagnosis separates test observations from problems identified by reading the source. The corrections below are proposed; they have not yet been implemented.

The aim is to make the batch results reliable under concurrent processing while retaining the program's ability to process files in parallel.

## 2. Before-fix stress-test evidence

The supplied `data/EXPECTED.txt` gives these expected results:

| Measure | Expected |
|---|---:|
| Grand shippable total | 822,257 |
| Held-case total | 73,815 |
| Distinct held-run notes | 740 |

I ran the original implementation with this command:

```powershell
java -cp target/classes BatchTally stress 200 16
```

This requested 200 stress-test iterations using 16 threads. The harness displays the first ten failing-run results and then its overall summary; it does not mean that only ten runs failed. In this test, all 200 runs were incorrect:

| Run | Grand total | Held cases | Held-run notes | Worker crash? |
|---:|---:|---:|---:|:---:|
| 0 | 633,766 | 59,651 | 547 | Yes |
| 1 | 758,301 | 69,989 | 578 | Yes |
| 2 | 185,892 | 17,307 | 24 | Yes |
| 3 | 668,182 | 73,815 | 627 | No |
| 4 | 795,297 | 73,692 | 599 | No |
| 5 | 797,749 | 73,815 | 562 | No |
| 6 | 717,592 | 66,036 | 552 | Yes |
| 7 | 795,996 | 73,815 | 519 | No |
| 8 | 798,998 | 73,815 | 649 | No |
| 9 | 789,132 | 73,815 | 618 | No |

The harness summary reported:

| Summary measure | Result |
|---|---:|
| Stress iterations | 200 |
| Incorrect runs | 200 |
| Runs with a worker crash | 41 |
| Correct runs | 0 |
| Log readers opened | 30,000 |
| Log readers recorded as closed | 0 |

**What this demonstrates:** the original implementation did not produce the expected aggregate results in any of the 200 iterations. Results varied between runs, worker crashes occurred in 41 iterations, and the instrumentation recorded no reader-close calls.

**Limits of this evidence:** the displayed output contains the first ten failing-run results plus the overall summary, not a separate result line for every iteration. The harness checks the grand total, held-case total and held-run note count. It does not verify every production-line total or compare the actual warning-message contents. The crash count shows that workers failed, but this summary alone does not identify the cause of every crash. The reader counters show calls recorded by the program's instrumentation; they are not an independent operating-system file-handle audit. The raw terminal output is preserved separately in `evidence/before-stress.txt`.

### 2.1 Runtime evidence: ConcurrentModificationException

The following representative worker stack trace shows a worker iterating over the shared `ArrayList` while it is being structurally modified:

```text
Exception in thread "pool-1-thread-43" java.util.ConcurrentModificationException
    at java.base/java.util.ArrayList$Itr.checkForComodification(ArrayList.java:1095)
    at java.base/java.util.ArrayList$Itr.next(ArrayList.java:1049)
    at BatchTally.addWarning(BatchTally.java:62)
    at BatchTally.processFile(BatchTally.java:52)
    at BatchTally.lambda$tally$0(BatchTally.java:71)
    at java.base/java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1144)
    at java.base/java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:642)
    at java.base/java.lang.Thread.run(Thread.java:1583)
```

The trace confirms a concurrency problem in `addWarning()`: it identifies the `ArrayList` iterator as the point where concurrent structural modification was detected. It is representative evidence for this failure mode; it does not establish that all 41 worker crashes had the same cause.

## 3. Defects identified in the source

### 3.1 Shared production totals are updated unsafely

The program stores per-line totals in a shared `HashMap`:

```java
final Map<String, Long> totals = new HashMap<>();
```

A `STANDARD` record updates a total using:

```java
totals.put(key, totals.getOrDefault(key, 0L) + value);
```

This is a read-add-write sequence, not one atomic operation. Two workers can read the same previous value and then overwrite one another's additions. In addition, `HashMap` is not designed for unsynchronized concurrent updates. This can explain missing production quantities and inconsistent totals under load.

### 3.2 The held-case counter can lose additions

The shared counter is declared as:

```java
long heldCases = 0;
```

The `QUALITY_HOLD` branch performs:

```java
heldCases = heldCases + value;
```

This is also a read-modify-write operation. Concurrent workers can overwrite one another's updates, causing the held-case total to be lower than expected.

### 3.3 The warning list is not thread-safe

Warnings are stored in a shared `ArrayList`:

```java
final List<String> warnings = new ArrayList<>();
```

`addWarning()` iterates over this list to check whether a message already exists, while other workers may add to it. A modification during iteration can cause `ConcurrentModificationException`. The check followed by insertion is also not atomic, so two workers could add the same warning.

The runtime evidence in Section 2.1 confirms that this unsafe access caused a `ConcurrentModificationException` in the captured worker. The stack trace does not establish that every worker crash in the stress run had this cause.

The current stress harness checks the warning count, not the actual warning contents; duplicate-warning behaviour should therefore also receive a direct test.

### 3.4 Log readers are not closed

`processFile()` opens a reader:

```java
BufferedReader r = openLog(f);
```

but does not close it. The reader should be managed with try-with-resources so it is closed after processing, including when an exception occurs. The baseline counters show 30,000 readers opened and zero recorded as closed. This supports the source-level finding that `processFile()` does not close its `BufferedReader`; it does not show that operating-system file-handle exhaustion occurred.

The instrumented `READERS_CLOSED` counter increments when the overridden `close()` method is entered, before `super.close()` executes. It therefore records a close-method call, not proof that the underlying close operation succeeded.

### 3.5 Executor completion and worker failures are not handled explicitly

After submitting tasks, `tally()` calls:

```java
pool.shutdown();
pool.awaitTermination(1, TimeUnit.MINUTES);
```

The boolean returned by `awaitTermination()` is ignored. If the one-minute wait expires before all tasks finish, the program can proceed to calculate totals while workers are still running. This is a conditional risk identified from the source; the baseline output does not prove that a timeout occurred.

Tasks are submitted with `execute()`, so the caller does not collect their outcomes through `Future` objects. Worker exceptions are not converted into an explicit failure result from `tally()`. The stress harness can count uncaught worker failures, but the normal batch path should also make incomplete processing visible to its caller.

### 3.6 Unknown record types are silently skipped

The processing logic has branches for `STANDARD` and `QUALITY_HOLD`, but no final branch that rejects an unsupported type. A record with another type can therefore be read without being processed or reported as an error. This is important for the planned `REWORK` type: it needs an explicit business rule and tests rather than being silently ignored or incorrectly included in another category.

## 4. Impact and priority

The most important risk is an incorrect shippable or held-case total. The report distinguishes production that can be shipped from cases that must remain on quality hold. Incorrect figures could lead the operations team to make inventory or shipment decisions using unreliable information.

The findings are prioritised as follows:

1. **Incorrect production and held-case totals** – can misrepresent the quantity available to ship or required to remain on hold.
2. **Missing, duplicated or incomplete warnings** – can make quality-hold follow-up unreliable; concurrent list access can also crash workers.
3. **Unclosed readers** – can accumulate open resources across files or repeated jobs.
4. **Unchecked executor termination and worker failures** – can allow incomplete processing to be mistaken for a completed report.
5. **Silently ignored record types** – can cause future record categories, including `REWORK`, to disappear from the tally without an explicit error.

The first three findings are directly relevant to the observed baseline failures or reader counters. The executor timeout and unsupported-type issues are source-level risks; the baseline test did not establish that either event occurred.

## 5. Planned corrections and design rationale

I intend to correct the defects without making the batch job single-threaded:

- **Per-line totals:** use `ConcurrentHashMap` with `merge()` so each per-key addition is atomic. Simply changing the map type while retaining the separate `getOrDefault()` and `put()` calls would not make the combined update atomic.
- **Held cases:** use an `AtomicLong` (or another suitable concurrent counter) so additions are not lost.
- **Warnings:** use a concurrent set and its atomic `add()` operation for deduplication. Sort warnings when presenting them if stable output order is required.
- **Readers:** use try-with-resources around each `BufferedReader`.
- **Executor:** check whether termination completed, define timeout and interruption behaviour, and propagate worker failures so the program cannot report a successful-looking partial tally.
- **Record types:** handle known types explicitly and reject unknown types with a useful error. Add `REWORK` only when its counting and warning rules are defined.

The corrected program must preserve the existing report's meaning: per-line shippable totals, held-case total, held-run note count, and grand shippable total. Any additional diagnostics should be separate from the required report fields.

## 6. Verification plan

After implementing the changes, I will:

1. Run the same stress command and compare all aggregate results with `data/EXPECTED.txt`.
2. Repeat the test and vary the thread count to check that results remain stable.
3. Confirm that no worker crashes occur and that the executor does not return before its tasks finish.
4. Confirm that the reader-open and reader-close counters balance, while recognising that these counters only measure the instrumented method calls.
5. Strengthen the checks to compare individual production-line totals and warning-message contents, not only aggregate counts.
6. Test that an unsupported record type is rejected and that any future `REWORK` behaviour follows its own defined rule.
7. Save the after-fix output separately from `evidence/before-stress.txt` and document one meaningful improvement made as part of the lab.

No correction is described here as completed. The before-fix results remain the baseline against which the implementation will be evaluated.

## Conclusion

The baseline test proves that the original batch job is unreliable under the tested 16-thread workload: all 200 iterations were incorrect, 41 had a worker crash, and the reader instrumentation recorded 30,000 opens with no closes. The representative stack trace confirms a `ConcurrentModificationException` in `addWarning()`, but does not establish the cause of every worker crash. Source inspection identifies the underlying risks: unsafe shared updates to the production map and held counter, unsafe warning-list access, and missing reader closure. It also identifies executor-handling and unsupported-record risks that require correction.

The next step is to commit this diagnosis before changing `BatchTally.java`. After that, the implementation can be corrected and tested against the same expected values, with before-and-after evidence kept separate.

## Post-implementation results and verification

This section records the completed implementation and later verification. It does not change the diagnosis or claim that the corrections below were already implemented when the historical sections were written.

### Completed implementation

- `TallyAccumulator` uses `ConcurrentHashMap.merge()` for per-line totals, `AtomicLong` for held-case accumulation, and a concurrent set for warning messages.
- `ParallelTallyProcessor` submits file work through futures and retrieves worker results so failures are propagated instead of returning a partial tally. It checks executor termination, handles timeout and failure cleanup with shutdown and termination waits, and restores the interrupt status when interrupted.
- `ShiftLogReader` uses try-with-resources for log readers. Its opened/closed counters are application instrumentation; matching counts do not independently prove operating-system file handles were released.
- `TallyResult` makes defensive copies of its line-total map and warning-message set, so snapshots are immutable.
- `ExpectedTallyCalculator` independently reads the logs and calculates expected totals sequentially; it does not reuse the concurrent accumulator's result. `TallyValidator` compares per-line totals, grand total, held cases, and warning messages with this input-derived result, then checks the aggregate values in `EXPECTED.txt`.
- Record-type decisions in both the concurrent accumulator and sequential expected calculator use exhaustive switch expressions. Adding a new enum value without explicitly handling it in both switch expressions causes a compilation error, making the missing handling visible before the application can run. `REWORK` has not been added or implemented; its counting and reporting rules must be defined first.
- Input validation rejects records with the wrong number of fields, blank or whitespace-only production-line or run identifiers, unsupported record types, non-numeric case counts, and negative case quantities. Zero case quantities remain valid. Expected aggregates must contain exactly three non-empty, non-negative numeric values. Unknown CLI commands and non-positive stress run or thread counts are also rejected.

### Verification evidence

The recorded post-fix results in `evidence/after-stress.txt` are:

| Stress runs | Threads | Correct | Incorrect | Failed | Readers opened | Readers recorded as closed |
|---:|---:|---:|---:|---:|---:|---:|
| 200 | 16 | 200 | 0 | 0 | 30,000 | 30,000 |

These counters report the application's recorded reader-open and reader-close calls. They are not an independent operating-system file-handle audit.

The current JUnit suite contains 27 tests across `ShiftRecordParserTest`, `TallyAccumulatorTest`, `ExpectedTallyCalculatorTest`, and `TallyValidatorTest`. The latest recorded `mvn test` run passed all 27 tests: 0 failures, 0 errors, and 0 skipped. The tests cover parser validation, sequential expected-result calculation, tally validation, concurrent accumulator updates, and immutable snapshots.

### Business impact and future record types

An undercounted held-case total could make quality-held stock appear available for shipment. Accurate separation of shippable production and held stock therefore matters to inventory and shipment decisions.

`REWORK` remains a future record type, not a supported feature. Its business rules must be agreed before it is added. The exhaustive switches ensure a new enum value cannot pass compilation without explicit handling in both the concurrent accumulation and sequential expected-calculation paths.

### Historical chronology

Git history confirms that the diagnosis commit (`e1afdef`) preceded the first implementation change (`3b917eb`). The original conclusion above remains a statement of the next steps planned at the time of diagnosis; this section records what was implemented and verified afterward.
