# Nsawam Cannery: Nightly Production Tally

Starter repository for the **Java Advanced** applied lab. Read the lab brief
alongside this repository; it explains the business, what you must deliver, and how
your work is assessed.

## What this is

This is the night job that reads the day's shift logs, one file per production line per shift, and totals the shippable cases each line produced, with quality-hold cases counted apart. It passes casual use, but under load it is unreliable: the totals are
sometimes wrong, now and then it crashes, and it leaks resources the longer it runs.
Your job is to work out why, fix it properly, and prove it is fixed, without changing
what it reports.

## Running it

Plain Java, no external dependencies. You need JDK 21. Sample data is already in `data/`.
The application entry point is `com.amalitech.training.cannery.BatchTally`.

```bash
mvn test

# run the job once and print the line totals
java -cp target/classes com.amalitech.training.cannery.BatchTally run

# reproduce the failures: runs the job many times and compares each result
# with the known correct answer (default 200 runs on 16 threads)
java -cp target/classes com.amalitech.training.cannery.BatchTally stress
java -cp target/classes com.amalitech.training.cannery.BatchTally stress 500 8

# regenerate the sample data (optional; rewrites data/ and the expected answer)
java -cp target/classes com.amalitech.training.cannery.BatchTally generate
```

## Code structure

- `model` contains production records, supported record types, and immutable tally results.
- `io` parses and reads shift logs and generates sample data.
- `tally` aggregates records and coordinates parallel execution.
- `validation` independently calculates expected results and compares them with `EXPECTED.txt`.
- `report` preserves the normal batch report format.
- `stress` runs repeated tallies and reports incorrect or failed runs.
- The root `BatchTally` class coordinates command-line execution.

Run `stress` first, before changing anything. It is your evidence: note how many runs
come out wrong, how many had a worker thread crash, and the count of log readers opened
and closed. Run it again after each fix.

## What to hand in

See the lab brief: DIAGNOSIS.md, committed before your first code change and using the
stress results as evidence; a corrected version that is right under load, with before and
after stress results; a short design rationale; and one improvement. You will talk
through your work in a live review.
