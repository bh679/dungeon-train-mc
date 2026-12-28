# Local CI pre-flight

`run-local.sh` runs the four jobs of `.github/workflows/build.yml` on your machine so a branch
is already green before you push, instead of discovering a red step after a long GitHub run.

```bash
scripts/ci/run-local.sh                 # everything: Gradle build + the three Python jobs
scripts/ci/run-local.sh --skip-build    # Python jobs only, about a minute
scripts/ci/run-local.sh --only net-checks
scripts/ci/run-local.sh --no-fetch      # skip refreshing origin/main before net-checks
```

| CI job | Locally |
|---|---|
| `build` + `tests` | `./gradlew build` in the background (with the daemon; CI uses `--no-daemon` and splits the tests over 4 machines). Started by an agent session it skips the tests: add `--remote-tests` |
| `modpack-checks` | the same `scripts/modpack`, `lost-city`, `advancements`, `difficulty`, `credits`, `assets` scripts. `check-mod-ids.py --verify` downloads the pinned jars once into `~/.cache/dungeontrain-modpack-jars`, the path CI caches |
| `net-checks` | `protocol-version.py --check` and its tests; `check-generated-untouched.py --base origin/main` (CI uses the PR's base branch) |
| `localization-checks` | parity, duplicates, validate-locale, provenance, placeholders and the test files |

Each step writes its output to `build/local-ci/<job>/<nn>-<slug>.log`; the terminal shows one
PASS/FAIL line per step and a list of failures at the end. Steps keep going after a failure so
one run reports everything red. Exit code is 0 only when every step passed.

## Testing on GitHub instead of on the Mac

Many sessions share one Mac, and past a few builds each one only slows the others: a 3 minute build
took 54 (Dec 2026). GitHub's machines are free for this repo and always calm, so run tests there:

```bash
git push                                       # it tests the pushed commit
scripts/ci/remote-test.sh                      # the whole suite, over 4 machines
scripts/ci/remote-test.sh '*PerkTreeTest'      # only these classes
scripts/ci/run-local.sh --remote-tests         # everything, with only the Java tests on GitHub
```

`tests.yml` does the work, for this script and for every PR. `gradle/test-shards.gradle` deals the
classes out, and `check-test-shards.py` fails the run unless every test class ran exactly once.
A part that crashed can be rerun with `gh run rerun <run id> --failed`: only its newest attempt counts.
`gradle/test-weights.properties` holds the slow classes' times, only to keep the four parts even.

### Agent sessions cannot run the whole suite here

`gradle/local-test-guard.gradle` holds agent sessions (`CLAUDECODE` / `AI_AGENT` set, `CI` not) to that:

| An agent runs | What happens |
|---|---|
| `./gradlew test`, also with `-PtestShard` | stops at once and names `remote-test.sh` |
| `./gradlew build`, `check` | builds, skips the tests, prints `[tests] The tests did not run here` |
| `./gradlew test --tests '*SomeTest'` | runs, if the names match at most 30 test classes |
| anything with `-PlocalTests` | runs |

Builds Brennan starts and GitHub are never touched.

### The jar from GitHub

`scripts/ci/remote-jar.sh` downloads the jars `build.yml` built for the branch's pull request (about 2
minutes after a push) into `build/remote-jar/`: enough for a Gate 2 jar size, `scripts/deptest` or
`scripts/serverpack/boot-check.sh` without a local build.

## The queue on this Mac

Builds an agent session starts share 3 places, and worktrees with a game open share 4
(`gradle/build-queue.gradle`). A build with nothing free waits, says who it waits for, and goes on by
itself: do not kill it or start a second one. A place frees itself when its Gradle process ends.
Builds Brennan starts never wait. `-PnoQueue` skips the queue; `-PbuildPlaces=N` and `-PgamePlaces=N`
change it. A place is also only given while the Mac's 1 minute load is under 36 (`-PmaxLoad=N`), one
every 30 s; after 10 minutes of waiting on the load alone (`-PmaxLoadWait=MIN`) a build goes anyway.
`[queue] waiting for the Mac to calm down` is that wait. `./gradlew queueSelfTest` takes and returns a
build place without compiling (`-PqueueDir`, `-PqueueLoadFile=<file holding a number>` to test it).
A game an agent opened closes after 2 hours unless it was launched with `-PkeepOpen`.
It also draws at most 10 frames a second once nobody has touched it for a minute, unless the launch measures
performance or takes pictures (`needsFrames` in `build.gradle`); `-PagentFps=false` turns that off and
`-PagentFps=<n>` sets another number. Games Brennan starts are never capped.

The Java compiler gets up to 4 GB of its own (`options.forkOptions.memoryMaximumSize` in `build.gradle`):
on this Mac Gradle runs on JDK 23, so javac runs in a separate worker that `org.gradle.jvmargs` does not
size, and a full compile ran out of memory at Gradle's 512 MB default. No init script or bigger
`org.gradle.jvmargs` is needed for `OutOfMemoryError` in `compileJava`.

## Keeping it in sync

The step list is hand-copied from `build.yml`. A drift guard at the end of the script compares
the set of `scripts/...py` paths named in the workflow with the set named in the script and
fails the run when they differ. When you add a step to `build.yml`, add it here too.
`LOCAL_CI_WORKFLOW=<path>` points the guard at another workflow file (used to test the guard).

## What it does not do

A local pass is strong evidence, not proof: CI runs on Linux, cold, with `--no-daemon`. The
GitHub run on the pull request is still required before a Gate 3 merge.
