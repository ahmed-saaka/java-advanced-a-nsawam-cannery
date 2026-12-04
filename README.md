# Nsawam Cannery: Nightly Production Tally

Nsawam Cannery processes shift-log files and reports shippable production by line, separately from cases on quality hold. `STANDARD` records contribute to a line's shippable total; `QUALITY_HOLD` records contribute to a held-case total and produce a warning.

The preserved pre-fix diagnosis identifies unsafe shared updates and warning handling, unclosed readers, incomplete worker-failure handling, and unsupported record types being silently skipped. The corrected application retains parallel file processing while protecting shared totals, closing readers, and propagating processing failures. The diagnosis and captured results are retained in `DIAGNOSIS.md` and `evidence/`; the diagnosis describes the baseline, not the current implementation.

The original starter Java source is unavailable in Git. The diagnosis commit contains only `DIAGNOSIS.md`, so its source-level analysis cannot be independently rechecked against the starter source from repository history.

## Prerequisites and dependencies

- JDK 21
- Maven

JUnit Jupiter 5.11.4 is declared as a test-scoped dependency, and Maven Surefire 3.5.2 runs the JUnit 5 tests. The application has no declared third-party runtime dependencies.

## Run the application

Run these commands from the repository root. The CLI supports `run`, `stress [runs [threads]]`, and `generate`; no arguments defaults to `run`. The normal run uses 8 worker threads. Stress defaults to 200 runs and 16 threads. Invalid commands or non-positive stress counts print usage and return exit code 2.

```powershell
# PowerShell
mvn test

# Normal batch report
java -cp "target\classes" com.amalitech.training.cannery.BatchTally run

# Stress harness (defaults: 200 runs, 16 threads)
java -cp "target\classes" com.amalitech.training.cannery.BatchTally stress

# Set stress runs and worker threads
java -cp "target\classes" com.amalitech.training.cannery.BatchTally stress 500 16

# Regenerate sample logs and expected aggregate
java -cp "target\classes" com.amalitech.training.cannery.BatchTally generate

# Override the data directory; quote the entire JVM property if the path has spaces
java "-Dcannery.data.dir=C:\work area\cannery data" -cp "target\classes" com.amalitech.training.cannery.BatchTally run
```

Equivalent POSIX shell commands:

```sh
mvn test
java -cp target/classes com.amalitech.training.cannery.BatchTally run
java -cp target/classes com.amalitech.training.cannery.BatchTally stress
java -cp target/classes com.amalitech.training.cannery.BatchTally stress 500 16
java -cp target/classes com.amalitech.training.cannery.BatchTally generate

# Quote the whole JVM property to preserve spaces in the directory name
java "-Dcannery.data.dir=/work area/cannery data" -cp target/classes com.amalitech.training.cannery.BatchTally run
```

The data directory defaults to `data` and can be overridden with the `cannery.data.dir` JVM system property, as shown above. The stress harness compares each parallel result with a sequential calculation from the input logs and the aggregate in `EXPECTED.txt` in the selected directory. The generator deletes existing `*.log` files in that directory, writes a new set of sample logs, and overwrites `EXPECTED.txt`. Back up any data you need before running it.

## Clean build outside the OneDrive workspace

A previous Windows investigation found that `mvn clean test` could not delete `target` in the OneDrive workspace. The investigation reported an inherited deny-delete-child (`DC`) ACL entry and reparse points; this was the leading explanation, not proof that ACLs were the only possible cause. No ACL or security settings were changed. When `clean` fails there, make a temporary copy outside OneDrive and run the clean build there.

PowerShell:

```powershell
$cleanRoot = Join-Path $env:TEMP ("nsawam-cannery-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $cleanRoot | Out-Null
Copy-Item -LiteralPath pom.xml, src, data -Destination $cleanRoot -Recurse
$buildExitCode = 0
Push-Location $cleanRoot
try {
    mvn clean test
    $buildExitCode = $LASTEXITCODE
}
finally {
    Pop-Location
    Remove-Item -LiteralPath $cleanRoot -Recurse -Force
}
exit $buildExitCode
```

POSIX shell:

```sh
set -eu
clean_root=$(mktemp -d)
trap 'rm -rf -- "$clean_root"' EXIT
cp -R pom.xml src data "$clean_root"/
(cd "$clean_root" && mvn clean test)
```

The temporary path is generated for this copy; do not substitute a broad or shared directory for it.

## Packages and responsibilities

Production sources are under `src\main\java\com\amalitech\training\cannery\`:

- `BatchTally` — application entry point; selects `run`, `stress`, or `generate` and wires the components.
- `io` — parses records, reads shift-log files, tracks successfully opened readers and close attempts through per-instance `ReaderMetrics`, and generates sample data.
- `model` — defines production records, the supported `RecordType` values, immutable `TallyResult` snapshots, and shared held-warning message formatting.
- `tally` — accumulates results safely and processes log files concurrently.
- `validation` — calculates expected totals sequentially from the logs and compares results with those totals and `EXPECTED.txt`.
- `report` — prints the normal batch report.
- `stress` — repeats the parallel tally and reports incorrect or failed runs.

## Concurrency and failure handling

`TallyAccumulator` uses `ConcurrentHashMap.merge` for per-line totals, an `AtomicLong` for held cases, and a concurrent set for warning messages. This keeps file processing parallel while protecting updates shared by workers.

`ParallelTallyProcessor` uses an `ExecutorCompletionService` to retrieve completed task results and notice worker failures without waiting for unrelated tasks. Its default processing deadline is one minute. On a worker failure, timeout, or interruption it cancels unfinished work, calls `shutdownNow()`, and waits up to 30 seconds for cleanup. Cleanup failures are attached as suppressed exceptions to the primary failure; interruption is propagated with the calling thread's interrupt status restored. The cleanup wait is bounded, so code that ignores interruption may outlive that wait; termination is not guaranteed in that case.

`ShiftLogReader` opens UTF-8 readers directly in try-with-resources. Each successfully opened reader increments `successfullyOpenedReaders`; the `closeAttempts` metric is incremented after the resource-close path is attempted, including when parsing or reading fails. Failed opens are not counted. A close-attempt count is application instrumentation, not independent proof that the operating system released a file handle. `ReaderMetrics` is injectable and per instance, avoiding shared static counters.

The stress runner prints stack traces for at most three failed iterations to keep diagnostics bounded, while the final summary retains the full failed-run count.

## Design decisions

- `ConcurrentHashMap.merge()` updates each line's total atomically. Synchronizing the entire job would unnecessarily serialize file processing.
- `AtomicLong` makes concurrent held-case increments safe; an ordinary shared `long` could lose updates when workers increment at the same time.
- A concurrent set supports thread-safe warning deduplication. An ordinary `ArrayList` with a separate check-then-add could race or fail during concurrent access.
- Submitting tasks to obtain `Future` objects lets the caller retrieve results and observe worker failures. Fire-and-forget execution would not provide that result channel.
- Try-with-resources attempts to close each reader even if reading or parsing throws. Manual closing risks missing cleanup on exceptional paths; the metric records close attempts, not independently verified operating-system handle release.
- Exhaustive switch expressions in `TallyAccumulator` and `ExpectedTallyCalculator` require explicit handling of enum values in those two calculation paths. A permissive `default` could hide a newly introduced record type from the tally logic.

## Validation and record types

`ExpectedTallyCalculator` independently builds a sequential result from the logs rather than reusing the concurrent accumulator. `TallyValidator` compares per-line totals, grand total, held cases, and warning messages with that result, and checks the grand total, held total, and warning count in `data\EXPECTED.txt`.

The parser rejects records without exactly four fields, blank or whitespace-only production-line and run identifiers, unsupported record names, non-numeric case counts, and negative case quantities. Zero cases are accepted. The CLI rejects unknown commands, and stress runs require positive run and thread counts.

Input validation is a meaningful improvement beyond fixing concurrency: malformed records or blank identifiers can make production events incomplete or difficult to trace, while unsupported types, non-numeric quantities, and negative quantities can misrepresent production or stock. The parser rejects invalid records with source-file context instead of silently ignoring them or allowing untrustworthy quantities into the tally, so the job reports an error rather than producing a plausible but inaccurate result.

The current record types are `STANDARD` and `QUALITY_HOLD`. Adding a new enum value without handling it in both exhaustive calculation switches causes a compilation error. This protection applies only to those two switch expressions: it does not automatically require changes to `TallyResult`, `TallyValidator`, `TallyReporter`, the `EXPECTED.txt` format, the sample-data generator, or their tests. The parser's `RecordType.valueOf` would accept a newly added enum name, but that does not define how its quantity should be counted or reported. `REWORK` is not implemented because its business rules have not been defined. Once those rules exist, the result model, expected aggregate and file format, validation, report, data generation, and tests should be reviewed and updated explicitly.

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

The repository retains historical before-and-after stress evidence:

| Historical evidence | Runs / threads | Incorrect | Failed runs | Correct | Readers opened / output-labelled "closed" |
|---|---:|---:|---:|---:|---:|
| Before fix (`evidence\before-stress.txt`) | 200 / 16 | 200 | 41 worker-crash runs | 0 | 30,000 / 0 |
| After fix (`evidence\after-stress.txt`) | 200 / 16 | 0 | 0 | 200 | 30,000 / 30,000 |
| Additional after-fix verification (`evidence\after-stress-500.txt`) | 500 / 16 | 0 | 0 | 500 | 75,000 / 75,000 |

The historical output's `closed` label comes from instrumentation used at that time. It is not the current `ReaderMetrics.closeAttempts` metric, and neither metric independently verifies operating-system file-handle release. The two recorded historical after-fix runs total 700 successful iterations, with zero incorrect results and zero failed runs.

An earlier separate 200-run, 16-thread check also reported 200 correct, 0 incorrect, 0 failed, and 30,000 readers opened / 30,000 recorded as closed; treat those counts as historical instrumentation as well. A previous normal-report comparison reported a match with the expected values: LINE_A 272,569, LINE_B 275,978, LINE_C 273,710, held cases 73,815 across 740 held runs, and grand shippable total 822,257. These earlier runs are not new Phase 5 executions.

The current JUnit suite contains 46 tests across `BatchTallyTest`, `SampleDataGeneratorTest`, `ShiftRecordParserTest`, `TallyAccumulatorTest`, `ExpectedTallyCalculatorTest`, `TallyValidatorTest`, `ShiftLogReaderTest`, `ParallelTallyProcessorTest`, `TallyReporterTest`, and `StressTestRunnerTest`. The Phase 5 `mvn test` run passed all 46 with 0 failures, 0 errors, and 0 skipped.

`ParallelTallyProcessorTest` checks prompt worker-failure propagation, timeout cancellation and bounded cleanup, worker termination, successful results, and interruption with restored status. `ShiftLogReaderTest` covers normal reading, parser failure, malformed UTF-8, and independent reader metrics. `TallyReporterTest` asserts the exact current report string, including labels, ordering, indentation, spacing, and final newline. It protects current output only; the original starter source and its report output are unavailable, so byte-for-byte compatibility with the historical report cannot be established.

`SampleDataGeneratorTest` checks representative generated records, the expected aggregate, and a SHA-256 digest of sorted filenames and file contents. A Phase 3 baseline comparison generated the pre-change version from `HEAD` and the current generator into separate temporary directories; filenames, contents, and `EXPECTED.txt` matched byte-for-byte, with both digests equal to `f83914cba9bda09b6c554afdc63cb50bea8f23d0b73ff7c3b363b17e7236bdb3`. The test rechecks the generated digest, while the direct comparison was a separate Phase 3 verification.

Fresh Phase 5 executions completed these end-to-end checks:

- `java -cp "target\classes" com.amalitech.training.cannery.BatchTally stress 500 16` completed 500 runs on 16 threads: 0 wrong, 0 failed, and 500 correct. It reported 75,000 log readers opened and 75,000 close attempts. The close-attempt count is instrumentation, not independent proof of operating-system file-handle release.
- `java -cp "target\classes" com.amalitech.training.cannery.BatchTally run` reported LINE_A 272,569, LINE_B 275,978, LINE_C 273,710, held cases 73,815 across 740 held runs, and grand shippable total 822,257.
- `Get-Content data\EXPECTED.txt` returned `822257,73815,740`. The fresh normal report totals matched these expected aggregates.

These are new Phase 5 results; the separately listed evidence files and earlier checks remain historical.

### Windows clean-build investigation

In the repository workspace, a previous `mvn clean test` failed during the Maven clean phase, before compilation or tests, with `Failed to delete ...\target\classes\com\amalitech\training\cannery\io`. The prior inspection reported an inherited Windows ACL entry, `Everyone:(I)(CI)(DENY)(DC)`, on repository and target directories; the `DC` permission concerns deleting child items and is the leading explanation, not a confirmed sole cause. The directories were reported as Microsoft reparse points under the OneDrive-backed workspace. Permissions and project configuration were not changed.

The Phase 5 source and tests passed `mvn clean test` in a temporary copy outside OneDrive: 46 tests, 0 failures, 0 errors, and 0 skipped. The exact unique copy was created under the user's local temporary directory and removed after the run. This confirms a clean build in that copy, not that the OneDrive ACL issue has been fixed. OneDrive and Microsoft Defender processes being present does not establish that either held a file; prior investigation could not confirm or rule out a specific process lock. Do not weaken ACLs or security settings to work around the clean failure.

## Live review

Be prepared to explain why map updates use `merge`, why held cases use an atomic counter, and how warning deduplication works; how futures and executor cleanup prevent partial success; how the sequential calculation checks the parallel result; and how exhaustive switches make omissions visible when adding a record type. Also explain why `REWORK` must wait for defined business rules.
