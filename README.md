# Nsawam Cannery: Nightly Production Tally

Nsawam Cannery processes shift-log files and reports shippable production by line, separately from cases on quality hold. `STANDARD` records contribute to a line's shippable total; `QUALITY_HOLD` records contribute to a held-case total and produce a warning.

The preserved pre-fix diagnosis identifies unsafe shared updates and warning handling, unclosed readers, incomplete worker-failure handling, and unsupported record types being silently skipped. The corrected application retains parallel file processing while protecting shared totals, closing readers, and propagating processing failures. The diagnosis and captured results are retained in `DIAGNOSIS.md` and `evidence/`; the diagnosis describes the baseline, not the current implementation.

## Prerequisites and dependencies

- JDK 21
- Maven

JUnit Jupiter 5.11.4 is declared as a test-scoped dependency, and Maven Surefire 3.5.2 runs the JUnit 5 tests. The application has no declared third-party runtime dependencies.

## Run the application

Run these commands from the repository root in PowerShell:

```powershell
# Compile and run the automated JUnit tests
mvn test

# Run the normal batch report (8 worker threads)
java -cp "target\classes" com.amalitech.training.cannery.BatchTally run

# Run the stress harness (defaults: 200 runs, 16 threads)
java -cp "target\classes" com.amalitech.training.cannery.BatchTally stress

# Choose the stress-run and worker-thread counts
java -cp "target\classes" com.amalitech.training.cannery.BatchTally stress 500 16

# Regenerate the sample logs and expected aggregate
java -cp "target\classes" com.amalitech.training.cannery.BatchTally generate
```

With no command, `BatchTally` runs the normal batch report. The stress harness compares each parallel result with a sequential calculation from the input logs and the aggregate in `data\EXPECTED.txt`. The generator deletes existing `*.log` files in `data\`, writes a new set of sample logs, and overwrites `data\EXPECTED.txt`. Back up any data you need before running it.

## Packages and responsibilities

Production sources are under `src\main\java\com\amalitech\training\cannery\`:

- `BatchTally` — application entry point; selects `run`, `stress`, or `generate` and wires the components.
- `io` — parses records, reads shift-log files and tracks reader opens/closes; generates sample data.
- `model` — defines production records, the supported `RecordType` values, and immutable `TallyResult` snapshots.
- `tally` — accumulates results safely and processes log files concurrently.
- `validation` — calculates expected totals sequentially from the logs and compares results with those totals and `EXPECTED.txt`.
- `report` — prints the normal batch report.
- `stress` — repeats the parallel tally and reports incorrect or failed runs.

## Concurrency and failure handling

`TallyAccumulator` uses `ConcurrentHashMap.merge` for per-line totals, an `AtomicLong` for held cases, and a concurrent set for warning messages. This keeps file processing parallel while protecting updates shared by workers.

`ParallelTallyProcessor` submits file work as futures, checks executor termination, and retrieves each future's result so worker failures reach the caller instead of producing a successful-looking partial report. On failure or timeout it requests cancellation and waits for executor cleanup; interruption is propagated with the interrupt status restored. `ShiftLogReader` uses try-with-resources for each log reader, including when parsing or reading fails.

## Design decisions

- `ConcurrentHashMap.merge()` updates each line's total atomically. Synchronizing the entire job would unnecessarily serialize file processing.
- `AtomicLong` makes concurrent held-case increments safe; an ordinary shared `long` could lose updates when workers increment at the same time.
- A concurrent set supports thread-safe warning deduplication. An ordinary `ArrayList` with a separate check-then-add could race or fail during concurrent access.
- Submitting tasks to obtain `Future` objects lets the caller retrieve results and observe worker failures. Fire-and-forget execution would not provide that result channel.
- Try-with-resources closes each reader even if reading or parsing throws. Manual closing risks missing cleanup on exceptional paths.
- Exhaustive switch expressions require explicit handling of enum values. A permissive `default` could hide a newly introduced record type from the tally logic.

## Validation and record types

`ExpectedTallyCalculator` independently builds a sequential result from the logs rather than reusing the concurrent accumulator. `TallyValidator` compares per-line totals, grand total, held cases, and warning messages with that result, and checks the grand total, held total, and warning count in `data\EXPECTED.txt`.

The parser rejects records without exactly four fields, blank or whitespace-only production-line and run identifiers, unsupported record names, non-numeric case counts, and negative case quantities. Zero cases are accepted. The CLI rejects unknown commands, and stress runs require positive run and thread counts.

Input validation is a meaningful improvement beyond fixing concurrency: malformed records or blank identifiers can make production events incomplete or difficult to trace, while unsupported types, non-numeric quantities, and negative quantities can misrepresent production or stock. The parser rejects invalid records with source-file context instead of silently ignoring them or allowing untrustworthy quantities into the tally, so the job reports an error rather than producing a plausible but inaccurate result.

The current record types are `STANDARD` and `QUALITY_HOLD`. Exhaustive switch expressions in both the concurrent accumulator and sequential expected calculator require explicit handling for every enum value; adding a new value without updating those processing paths causes compilation to fail. `REWORK` is not implemented. Its business rules must be defined before it is added.

## Verification evidence

The repository retains the captured before-and-after stress evidence:

| Evidence | Runs / threads | Incorrect | Failed runs | Correct | Readers opened / closed |
|---|---:|---:|---:|---:|---:|
| Before fix (`evidence\before-stress.txt`) | 200 / 16 | 200 | 41 worker-crash runs | 0 | 30,000 / 0 |
| After fix (`evidence\after-stress.txt`) | 200 / 16 | 0 | 0 | 200 | 30,000 / 30,000 |
| Additional after-fix verification (`evidence\after-stress-500.txt`) | 500 / 16 | 0 | 0 | 500 | 75,000 / 75,000 |

The two recorded after-fix runs total 700 successful iterations, with zero incorrect results and zero failed runs.

The reader counts are application instrumentation, not an independent operating-system file-handle audit. The current JUnit suite contains 27 tests across `ShiftRecordParserTest`, `TallyAccumulatorTest`, `ExpectedTallyCalculatorTest`, and `TallyValidatorTest`; the latest recorded `mvn test` run executed all 27 with 0 failures, 0 errors, and 0 skipped. The tests cover parsing and validation, sequential calculation, concurrent accumulator updates, and immutable tally snapshots.

## Live review

Be prepared to explain why map updates use `merge`, why held cases use an atomic counter, and how warning deduplication works; how futures and executor cleanup prevent partial success; how the sequential calculation checks the parallel result; and how exhaustive switches make omissions visible when adding a record type. Also explain why `REWORK` must wait for defined business rules.
