# Evaluation

This module holds the evaluation of Hive: accuracy tests and a network benchmark. One command runs both and writes a report.

```powershell
.\run eval all --url 192.168.43.1:8090 --note "phone hotspot, laptop 2 m away"
```

## What it measures

| Test                   | Target                                               | Where                               |
| ---------------------- | ---------------------------------------------------- | ----------------------------------- |
| Import                 | 50 of 50 questions exact, from CSV and from JSON     | On the laptop                       |
| Scoring                | 50 of 50 answers get their known result              | On the laptop                       |
| Joins (R1)             | At least 90% of 10 joins within 5 s                  | Phone host and Cloud Run            |
| Question delivery (R2) | At least 95% of 100 updates within 1 s, to 5 Players | Phone host and Cloud Run            |
| Answer recording (R3)  | At least 99% of acknowledged answers recorded        | Local server, phone host, Cloud Run |
| Reconnects (R4)        | At least 90% of 10 reconnects within 10 s            | Phone host and Cloud Run            |

The laptop plays the Host and every Player. Each session that the benchmark makes ends when the benchmark finishes, also after an error.

## Before the first run

1. In Supabase, open Authentication > URL Configuration and add `http://localhost:53682/**` to the redirect URLs. The benchmark signs in with Google in the browser and gets the sign-in back on that address.
2. In Google Cloud, the OAuth web client of the app must list `https://<your project>.supabase.co/auth/v1/callback` as an authorized redirect URI. Supabase shows this address in Authentication > Providers > Google.
3. `%USERPROFILE%\.gradle\gradle.properties` must have `hive.serverUrl`, `hive.supabaseUrl`, and `hive.supabaseKey`, as for a release build.

## Each run

1. On the phone, turn on the hotspot and connect the laptop to it. The phone can share its mobile data, so that the laptop also reaches Cloud Run.
2. In Hive on the phone, host a session "On this phone" and leave it open in the lobby. The lobby shows the address, such as `192.168.43.1:8090`.
3. Open PowerShell as administrator in the repository folder. The reconnect test adds a Windows Firewall rule named "Hive evaluation reconnect drop" for a few seconds at a time, and removes it at the end, also after an error or Ctrl+C.
4. Run `.\run eval all --url <address> --note "<conditions>"`. Sign in with Google when the browser opens.
5. Wait a few minutes. The command prints each result as PASS or FAIL, and the folder of the report.

Options:

- `--drop software` closes the connection in the benchmark instead of using the firewall. It needs no administrator rights.
- `--no-cloud` skips Cloud Run and the sign-in.
- Without `--url`, the phone host is not measured.

## The report

Each run writes a folder in `evaluation-reports`, which Git ignores. The folder is named by date and commit, such as `evaluation-reports\2026-11-29-874f2ad`. Another run with the same date and commit gets `-2`, then `-3`.

- `evaluation-report-<date>.md`: the results table with the target, the result, and PASS or FAIL for each mode, and the date, version, commit, servers, and conditions.
- `summary-<date>.csv`: the same table, for Word or Excel.
- `joins-<date>.csv`, `question-delivery-<date>.csv`, `answer-recording-<date>.csv`, `reconnects-<date>.csv`, `import-<date>.csv`, and `scoring-<date>.csv`: every measurement. Question delivery has each Player's time.

The sign-in token stays in memory while the benchmark runs. It is never printed or saved.
