# Hive evaluation, 2026-11-29

- Date and time: 2026-11-29 17:07 (Asia/Manila)
- Hive version: v0.2.0-3-g21d3a1f (commit 21d3a1f)
- Conditions: Xiaomi Redmi Note 12 4G (23021RAAEG), Android 14 / HyperOS 1.0.12.0, phone hotspot, laptop ~1 m away
- Phone host: http://10.21.227.217:8090, health ok, mode phone, API 1, server version not reported by /v1/health
- Reconnect drop: Windows Firewall rule "Hive evaluation reconnect drop" blocks this program's traffic
- Players: simulated by the laptop that ran the evaluation, 5 in each session for question delivery and answer recording

## Results

| Metric | Target | Mode | Result | Details | Verdict |
| --- | --- | --- | --- | --- | --- |
| Import accuracy | 50 of 50 questions, CSV and JSON | local | 50/50 questions exact in each format | | **PASS** |
| Scoring accuracy | 50 of 50 answers | local | 50/50 answers scored as expected | | **PASS** |
| Join time (R1) | at least 90% of 10 joins within 5 s | phone host | 10/10 within 5 s (100%) | median 27 ms, 95th percentile 53 ms, max 53 ms | **PASS** |
| Join time (R1) | at least 90% of 10 joins within 5 s | Cloud Run | not run | | **NOT RUN** |
| Question delivery (R2) | at least 95% of 100 updates within 1 s, to all 5 Players | phone host | 100/100 within 1 s (100%) | median 59 ms, 95th percentile 89 ms, max 118 ms | **PASS** |
| Question delivery (R2) | at least 95% of 100 updates within 1 s, to all 5 Players | Cloud Run | not run | | **NOT RUN** |
| Answer recording (R3) | at least 99% of acknowledged answers | local server | 100/100 recorded correctly (100%) | 100 of 100 answers acknowledged | **PASS** |
| Answer recording (R3) | at least 99% of acknowledged answers | phone host | 100/100 recorded correctly (100%) | 100 of 100 answers acknowledged | **PASS** |
| Answer recording (R3) | at least 99% of acknowledged answers | Cloud Run | not run | | **NOT RUN** |
| Reconnect time (R4) | at least 90% of 10 reconnects within 10 s | phone host | 10/10 within 10 s (100%) | median 51 ms, 95th percentile 143 ms, max 143 ms | **PASS** |
| Reconnect time (R4) | at least 90% of 10 reconnects within 10 s | Cloud Run | not run | | **NOT RUN** |

## Notes

- Each test has one warm-up attempt first. The warm-up is in the CSV files, but not in the results.
- Each attempt fails after 10 s without an answer. A failed attempt does not stop the other attempts.
- Question delivery is timed from sending Next until each of the 5 Players has the event and the state that shows the new question. The slowest Player's time counts.
- Reconnects are timed from the moment the network returns until the Player has the room's state again. The network is away for 2 s with the firewall drop, and the Player tries again every 250 ms.
- The local server is the Hive server on this laptop, which the answer recording test starts on a localhost port. It has no network delay.
- Local server: answers acknowledged: 100 of 100.
- Local server: answers stored: 100 of 100.
- Local server: same-key resends returning the first receipt: 20 of 20.
- Local server: new-key resends refused: 5 of 5.
- Local server: Players with the expected score: 10 of 10.

## Files

- `summary-2026-11-29.csv`
- `joins-2026-11-29.csv`
- `question-delivery-2026-11-29.csv`
- `answer-recording-2026-11-29.csv`
- `reconnects-2026-11-29.csv`
- `import-2026-11-29.csv`
- `scoring-2026-11-29.csv`
