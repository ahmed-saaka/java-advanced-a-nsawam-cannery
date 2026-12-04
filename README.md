# Nsawam Cannery: Nightly Production Tally

Nsawam Cannery processes shift-log files and reports shippable production by line, separately from cases on quality hold. `STANDARD` records contribute to a line's shippable total; `QUALITY_HOLD` records contribute to a held-case total and produce a warning.

The preserved pre-fix diagnosis identifies unsafe shared updates and warning handling, unclosed readers, incomplete worker-failure handling, and unsupported record types being silently skipped. The corrected application retains parallel file processing while protecting shared totals, closing readers, and propagating processing failures. The diagnosis and captured results are retained in `DIAGNOSIS.md` and `evidence/`; the diagnosis describes the baseline, not the current implementation.

The original starter Java source is unavailable in Git. The diagnosis commit contains only `DIAGNOSIS.md`, so its source-level analysis cannot be independently rechecked against the starter source from repository history.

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
- Exhaustive switch expressions in `TallyAccumulator` and `ExpectedTallyCalculator` require explicit handling of enum values in those two calculation paths. A permissive `default` could hide a newly introduced record type from the tally logic.

## Validation and record types

`ExpectedTallyCalculator` independently builds a sequential result from the logs rather than reusing the concurrent accumulator. `TallyValidator` compares per-line totals, grand total, held cases, and warning messages with that result, and checks the grand total, held total, and warning count in `data\EXPECTED.txt`.

The parser rejects records without exactly four fields, blank or whitespace-only production-line and run identifiers, unsupported record names, non-numeric case counts, and negative case quantities. Zero cases are accepted. The CLI rejects unknown commands, and stress runs require positive run and thread counts.

Input validation is a meaningful improvement beyond fixing concurrency: malformed records or blank identifiers can make production events incomplete or difficult to trace, while unsupported types, non-numeric quantities, and negative quantities can misrepresent production or stock. The parser rejects invalid records with source-file context instead of silently ignoring them or allowing untrustworthy quantities into the tally, so the job reports an error rather than producing a plausible but inaccurate result.

The current record types are `STANDARD` and `QUALITY_HOLD`. Adding a new enum value without handling it in both exhaustive calculation switches causes a compilation error. This protection applies only to those two calculation paths: it does not automatically require changes to `TallyResult`, `TallyValidator`, `TallyReporter`, the `EXPECTED.txt` format, the sample-data generator, or their tests. The parser's `RecordType.valueOf` would accept a newly added enum name, but that does not define how its quantity should be counted or reported. `REWORK` is not implemented because its business rules have not been defined. Once those rules exist, the result model, expected aggregate and file format, validation, report, data generation, and tests should be reviewed and updated explicitly.

### Adding a new production record type safely

First, obtain and document the cannery's rules for how the new type is counted and reported. Only then add its value to `RecordType`. `RecordType.valueOf()` recognizes a matching enum name in an input record, but it does not define that name's business meaning.

`TallyAccumulator` and `ExpectedTallyCalculator` each contain an exhaustive switch expression with no `default` branch. Adding an enum value makes the compiler require explicit handling in both the concurrent calculation and the independent sequential expected calculation. Keep these calculations separate: the sequential calculation is an independent reference for checking the concurrent result. Reusing the same calculation implementation for both could allow the same defect to affect the result and its expected comparison.

Use this review checklist when extending the record type:

- [ ] **`ShiftRecordParser`:** confirm the accepted input format and that the new type is parsed with the existing validation and source-file error context.
- [ ] **`TallyAccumulator` and `ExpectedTallyCalculator`:** implement the approved rule in both calculation paths and compare their results.
- [ ] **`TallyResult`:** decide whether the type requires an additional result value, while preserving the distinction between shippable and held cases.
- [ ] **`TallyValidator`:** update validation and the expected aggregate or `EXPECTED.txt` file format if the approved rule requires new values.
- [ ] **`TallyReporter`:** review the output needed for the new value. Keep the existing report unchanged unless the business approves a reporting change.
- [ ] **`SampleDataGenerator`:** update generated records and expected values only to reflect the approved rules.
- [ ] **Unit, integration, and stress tests:** cover parsing, both calculations, validation, reporting, generated data, and repeated parallel results as applicable.

Of these items, Java's compile-time protection covers the two exhaustive calculation switches only. The remaining checklist items require deliberate developer review and tests; they are not automatically enforced by the compiler. In particular, do not assign `REWORK` to either shippable or held totals until the cannery supplies its counting rules.

## Verification evidence

The repository retains the captured before-and-after stress evidence:

| Evidence | Runs / threads | Incorrect | Failed runs | Correct | Readers opened / closed |
|---|---:|---:|---:|---:|---:|
| Before fix (`evidence\before-stress.txt`) | 200 / 16 | 200 | 41 worker-crash runs | 0 | 30,000 / 0 |
| After fix (`evidence\after-stress.txt`) | 200 / 16 | 0 | 0 | 200 | 30,000 / 30,000 |
| Additional after-fix verification (`evidence\after-stress-500.txt`) | 500 / 16 | 0 | 0 | 500 | 75,000 / 75,000 |

The two recorded after-fix runs total 700 successful iterations, with zero incorrect results and zero failed runs.

The reader counts are application instrumentation, not an independent operating-system file-handle audit. A fresh 200-run, 16-thread stress check also completed with 200 correct, 0 incorrect, 0 failed, and 30,000 readers opened / 30,000 recorded as closed. The normal report matched `data\EXPECTED.txt`: LINE_A 272,569, LINE_B 275,978, LINE_C 273,710, held cases 73,815 across 740 held runs, and grand shippable total 822,257.

The current JUnit suite contains 32 tests across `ShiftRecordParserTest`, `TallyAccumulatorTest`, `ExpectedTallyCalculatorTest`, `TallyValidatorTest`, `ShiftLogReaderTest`, `ParallelTallyProcessorTest`, and `TallyReporterTest`. The latest `mvn test` run passed all 32 with 0 failures, 0 errors, and 0 skipped.

`ParallelTallyProcessorTest` checks that a worker parsing failure reaches the caller instead of returning a tally, that the worker terminates, and that interruption is propagated with the processing thread's interrupt status restored while the worker is stopped. `ShiftLogReaderTest` checks the reader counters after normal processing and a parsing failure. These counters record the application's close path; they do not prove operating-system file-handle closure. `TallyReporterTest` asserts the exact current report text, including labels, order, spacing, and numeric output. It protects current output only; the original starter source and its report output are unavailable, so byte-for-byte compatibility with the historical report cannot be established.

The processor's one-minute timeout-expiry path is not covered by a focused test; the interruption test covers cancellation and cleanup, but does not simulate that timeout. A low-level I/O failure after a reader has opened is also not induced separately from a parsing failure.

### Windows clean-build investigation

In the repository workspace, `mvn clean test` fails during the Maven clean phase, before compilation or tests, with `Failed to delete ...\target\classes\com\amalitech\training\cannery\io`. Inspection found an inherited Windows ACL entry, `Everyone:(I)(CI)(DENY)(DC)`, on the repository and target directories. The `DC` permission denies deleting subdirectories and files; this is the leading explanation for Maven's deletion failure. The directories are Microsoft reparse points under the OneDrive-backed workspace. I did not change permissions or project configuration.

The same source and tests passed `mvn clean test` in a temporary copy outside the OneDrive workspace: 32 tests, 0 failures, 0 errors, and 0 skipped. At inspection time no Maven or Surefire process was running; the two Java processes were Red Hat Java language servers. OneDrive and Microsoft Defender processes were present, but that alone does not establish that either held a file. Windows local open-file tracking was disabled, and the open-file query was denied access, so a specific process lock or antivirus/sync lock could not be confirmed or ruled out. `ParallelTallyProcessor` shuts down its executor on success, requests cancellation on failure, and waits for termination; worker termination and interruption cleanup are covered by the focused tests described above.

## Live review

Be prepared to explain why map updates use `merge`, why held cases use an atomic counter, and how warning deduplication works; how futures and executor cleanup prevent partial success; how the sequential calculation checks the parallel result; and how exhaustive switches make omissions visible when adding a record type. Also explain why `REWORK` must wait for defined business rules.
