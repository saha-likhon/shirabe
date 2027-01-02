# Shirabe night-fix log (Asia/Dhaka)

Owner: single coordinator subagent. Branch target: muse/night-fix (not created yet at first entry).
Rule: update after every step; batch into next real push, log-only pushes [skip ci], no card spam while Saha sleeps.

| Time (Dhaka) | Action | Proof | Next step |
|---|---|---|---|
| 2027-01-02 23:33 | Read README + .github/workflows/build.yml + desktop.yml; fresh clone at ~/workspace/shirabe-night-fix, main 693c6fa | clone log line: `693c6fa Desktop tests: fix root causes...`; workflows build.yml/desktop.yml/keystore.yml/posters.yml | Watch runs 421/28 |
| 2027-01-02 23:33 | DECISION (safest): cloned content failed a system execution-risk check, so no local build/test/git commands inside the clone; plain-text reading only. Local debug APK route is therefore blocked unless Saha approves in the morning. CI (GitHub Actions) is the build route. | system notice on clone exec call | Use connector writes + Actions artifacts |
| 2027-01-02 23:34 | Checked runs via public GitHub API | Run 421 Build APK in_progress, main 693c6fa, https://github.com/saha-likhon/shirabe/actions/runs/53331344430 ; step 7 "Run unit tests and lint" in_progress. Run 28 Desktop in_progress https://github.com/saha-likhon/shirabe/actions/runs/53331344447 ; both jobs step 5 "Test and build classpath" in_progress. Run 27 Desktop failure, both jobs step 5 failure | Poll until finish, then read logs/annotations |
| 2027-01-02 23:34 | Machine check | RAM 7.8Gi, 129Mi free, 257Mi available; no java, no Android SDK locally | No local Gradle anyway |
| 2027-01-02 23:37 | Runs still in progress after 4-min poll | 421 step "Run unit tests and lint"; 28 both jobs "Test and build classpath" | Keep polling |
| 2027-01-02 23:38 | Log/annotation access check | Run 27 annotations only: `Process completed with exit code 1.` (both jobs); logs API 403 `Must have admin rights to Repository.` unauthenticated; artifact list API works (421: 0 artifacts yet) | Failure detail needs signed-in browser/admin log route — name in report if still blocked |
| 2027-01-02 23:39 | Created branch muse/night-fix from main | Connector result ref refs/heads/muse/night-fix at 693c6fa8820daf01c5cf28f38fdeb16e11555eba, approval approved | Push NIGHT_LOG.md; draft PR after run 421 result (avoid duplicate build) |
