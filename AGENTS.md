# Notes for AI agents

Go API (`internal/`, one package per feature), PostgreSQL, and a React + TypeScript frontend (`web/src/`, built by Vite into `web/dist/` and embedded in the binary). The native Android app (Kotlin, Compose, Hilt; RudWallet's setup) is in `android/`, see android/README.md. README.md explains the layout and how to add a feature; follow `internal/routine`.

## Verify your work before calling it done

**On local, always run targeted commands first — never run full `./verify.sh` or full test suites locally if a targeted check or CI can do it.** Whenever you want a full check, **use GitHub CI instead**: CI's `verify` job runs `./verify.sh` (go vet, all Go tests, browser tests) and the `android` job runs the Android build, tests and lint, on every pull request and on pushes to `main`:

1. Commit, push your branch (never `main`), and open a **draft** pull request if the branch doesn't have one yet (CI doesn't run on plain branch pushes).
2. Follow it with `gh pr checks <number> --watch`.
3. Download the results with `./ci-results.sh <number>` into `ci-results/pr-<number>/` (`e2e-results`: the browser tests' screenshots and failures; `native-screenshots`: the Android screens). It prints which commit each set is from; wait for CI on your last push. It reads them from the pull request's `ci-pr-<number>` pre-release, which works from a cloud session; `gh run download` fetches the same as artifacts but from a storage host the cloud sandbox blocks. When a browser test fails, read its `test-failed-1.png` before guessing.
4. Report what CI actually printed (and say the result came from CI, not from this machine). If a job was skipped or couldn't run, say so.

### Targeted local checks (run these first while working)

Run only the narrowest check for what you changed, and let CI run the full suite:

- **Go:** `go vet ./internal/<pkg>` and `go test ./internal/<pkg> -run <TestName>`. Plain `go test` **skips** DB integration tests (they need `TEST_DATABASE_URL`); use `./verify.sh go` only when local integration tests are specifically needed, otherwise let CI run them.
- **Web:** `cd web && npm run typecheck` (run `npm install` first if needed; or `npm run build` to also check the Vite bundle). The Docker build type-checks the frontend, so a TypeScript error fails verify.
- **Browser (E2E):** `./verify.sh e2e tests/<file>.spec.js` or `./verify.sh e2e -g <pattern>` (narrow to the relevant spec or test rather than running all browser tests). When one fails, read its screenshot at `e2e/test-results/<test>/test-failed-1.png` before guessing.
- **Android:** `cd android && ./gradlew :<module>:testDebugUnitTest --tests '*<TestName>'` (JDK 21 and the Android SDK; `./gradlew lintNative` when checking lint). `./verify.sh` doesn't cover `android/`. Only run the full `./gradlew testDebugUnitTest -Proborazzi.test.record=true` locally when you specifically need the screens drawn (into each module's `build/outputs/roborazzi/`); otherwise let CI's `android` job run the full suite, lint and release build, and keep them as `native-screenshots`.

### Full local verify (last resort only)

Run full `./verify.sh` locally **only** when the user explicitly asks for it, or when you can't push (no remote access, or the user doesn't want a PR yet):

```sh
./verify.sh                 # everything: go vet, all Go tests, browser tests (prefer CI)
./verify.sh go              # Go only (unit + integration tests)
./verify.sh e2e -g routine  # browser tests only; extra args go to `playwright test`
```

- It needs only Docker. It builds the working tree, runs it against a throwaway database, and tears everything down. It ends with `VERIFY PASSED` or `VERIFY FAILED`, or, if another run in this folder is in progress, stops at once with `VERIFY BUSY` (exit 3) without touching it: two runs at once would share one database. Screenshots land in `e2e/test-results/`.
- **One local verify at a time.** Check `docker compose ls` first: if another folder's `<folder>-verify` project is running (another session verifying a different diff), don't start a second one; use CI.
- **If this machine can't run it, let CI run it.** That means: it printed `VERIFY BUSY`, Docker won't start, or the user says the machine is busy.
- Report what the run actually printed. If something was skipped or couldn't run, say so.

## Show the user what changed

The user reviews changes by looking at them, not by deploying them. When you change anything visible:

1. Extend a browser test in `e2e/tests/` (one file per feature; import `{ test, expect }` from `./fixtures`, which fails on any console error or CSP violation). For new screens, add a step to `e2e/tests/screens.spec.js`, which saves phone and desktop screenshots.
2. Verify (on CI, as above, or with a targeted `./verify.sh e2e ...`), then **Read the screenshots** from `./ci-results.sh` (or `e2e/test-results/` after a local run) and check the change looks right at both widths.
3. On the user's machine, run `./preview.sh` and tell the user: "Preview at http://localhost:8081, sign in as preview@example.com / preview-password", plus what to click to see the change. In a cloud session the user can't open that address, so send them the screenshots instead. You don't need to stop it: it stops by itself after two hours (`PREVIEW_MINUTES`), when the PR from its branch is merged, and when this session ends (`.claude/hooks/session-end.sh`, which also clears anything a killed `verify.sh` left).

## Rules

- **Production is on AWS, deployed only by CI** when `main` changes (`.github/workflows/ci.yml`; infrastructure in rudnam/rudnam-infra). Nothing on this machine is production: the Compose project named after this folder is local development. `verify.sh` and `preview.sh` use their own projects (`<folder>-verify`, `<folder>-preview`). Don't push to `main` or run AWS commands against production unless asked.
- Never edit a migration in `internal/db/migrations/` that may have been deployed; add a new file numbered one above the highest. The number is the version recorded in `schema_migrations`, so never reuse one, even a deleted migration's: a database that ran it would silently skip the new file. Keep each migration compatible with the previous release (README.md, "Production").
- **Fetch and merge `origin/main` into your branch before starting work** (worktrees and local branches may be branched from a stale `main`), before choosing a migration number, and again before opening a pull request. Several branches are usually open at once, and they all add to the ends of the same files (`web/src/locales/ja.ts`, `web/src/api.ts`, `web/src/styles.css`, the README's tables), so a branch that falls behind conflicts. Merge rather than rebase a branch you've pushed. A clash between two migrations with the same number isn't a git conflict, so `internal/db`'s tests check for it.
- **Keep the API backward compatible** once anything but this server's own web page calls it (an installed mobile app, which can be months old, or an MCP client): add fields and endpoints; don't rename, remove or change the meaning of existing ones.
- Every query on user data is scoped by user ID in the feature's `Store`. Another user's row is a 404, not a 403.
- Handlers return errors: `httpx.Errorf(status, msg)` for messages the user should see, and any other error for a logged 500. Don't leak internal errors to the client.
- Keep dependencies minimal: standard library first in Go; no new npm packages without a clear reason.
- When you add or change an endpoint, a setting or a package, update its table in README.md (API, Configuration, or How the code is organized).

## Environment gotchas

On the user's machine (WSL + Docker Desktop):

- Containers can't reach a server started in WSL, and `--network host` means the Docker VM, not WSL. Run things in Docker, as the scripts do.
- Playwright's browsers can't launch directly on this host (missing system libraries). Use `./verify.sh e2e`.
- `JAVA_HOME`, `ANDROID_HOME` and other toolchain paths are set in `~/.bashrc`, which non-interactive shells don't source.
