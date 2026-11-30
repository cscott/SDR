# SDR: per-patchset CI via GitHub Actions

Nov 29, 2026 · @C. Scott Ananian

## Overview

Every Gerrit patchset is tested on GitHub's runners and voted Verified ±1 back on the change; nothing runs on the Linode except Gerrit itself.

&#91;embedded content: CI flow · patchset to vote, merge to cleanup\]

- **Replication** pushes `main`, tags, and each patchset ref `refs/changes/NN/<change>/<ps>` to GitHub as a branch `gerrit/changes/NN/<change>/<ps>`. NoteDb meta refs are not replicated.
- **`test.yml`** runs `ant test` on pushes to `main` and to `gerrit/changes/**`.
- **`vote.yml`** fires when a `test` run on a patchset branch completes, and posts the result to Gerrit as the `ci-bot` account.
- **`cleanup.yml`** runs after every push to `main` and daily, and deletes the branches of merged or abandoned changes.

Security model:

- The Gerrit credential lives in a GitHub *environment* limited to `main`. `vote.yml` runs via `workflow_run`, which always executes the copy on `main`; a patchset's own workflows run on `gerrit/changes/**` and are refused the environment, so an unmerged patch cannot read the secret.
- A ruleset on `main` lets only deploy keys (Gerrit replication) push, so a patchset's workflow cannot use `GITHUB_TOKEN` to write to `main`.
- `ci-bot` can only vote Verified. The residual risk is a patch editing `test.yml` to pass trivially and earn V+1, which shows up in review as a workflow-file change.

## 1. Gerrit: bot account, label, permissions

1. Create the bot in the built-in Service Users group (it needs no SSH key; it only uses REST):

   ```sh
   ssh -p 29418 cscott@gerrit.cscott.net gerrit create-account \
     --full-name "'CI Bot'" --group "'Service Users'" ci-bot
   ```
2. Give it an HTTP credential and save the output for step 3 of the GitHub section:

   ```sh
   ssh -p 29418 cscott@gerrit.cscott.net gerrit set-account --generate-http-password ci-bot
   ```

   If your Gerrit version has replaced HTTP passwords with auth tokens, create a token for `ci-bot` instead, as that version's account docs describe.
3. Add the Verified label and its submit requirement to SDR's `project.config` (Repositories → SDR → Commands → **Edit repo config**, then publish, +2 and submit the edit):

   ```ini
   [label "Verified"]
   	function = NoBlock
   	defaultValue = 0
   	value = -1 Fails
   	value = 0 No score
   	value = +1 Verified
   	copyCondition = changekind:NO_CODE_CHANGE
   [submit-requirement "Verified"]
   	submittableIf = label:Verified=MAX AND -label:Verified=MIN
   ```

   `copyCondition` keeps the vote across commit-message-only edits; a rebase or code change is retested.
4. In **SDR → Access → Edit**, under `refs/heads/*`, add **Label Verified** with range −1..+1 for **Service Users**. Use the Access page so Gerrit fills in the group UUID.
5. Confirm anonymous users can read SDR (the `All-Projects` default). `cleanup.yml` queries Gerrit without credentials:

   ```sh
   curl -s 'https://gerrit.cscott.net/changes/?q=project:SDR&n=1' | head -c 200
   ```

## 2. Replication to GitHub

This assumes the deploy key from the original replication setup: `/var/gerrit/.ssh/id_ed25519` added to cscott/SDR with write access, and `github.com` in `/var/gerrit/.ssh/known_hosts`.

`/var/gerrit/site/etc/replication.config`, owned by `gerrit`:

```ini
[gerrit]
	autoReload = true
	replicateOnStartup = false

[remote "github"]
	url = git@github.com:cscott/${name}.git
	projects = SDR
	push = refs/heads/main:refs/heads/main
	push = refs/tags/*:refs/tags/*
	push = +refs/changes/*:refs/heads/gerrit/changes/*
	replicateNoteDbMetaRefs = false
	replicatePermissions = false
	mirror = false
	timeout = 30
```

- `main` has no `+`: if GitHub `main` ever diverges, replication fails loudly rather than overwriting it.
- `replicateNoteDbMetaRefs = false` keeps `refs/changes/*/meta` and other NoteDb refs off GitHub, so votes and comments don't create branches there.
- `mirror = false` means Gerrit never deletes GitHub branches; `cleanup.yml` does that.

`autoReload` picks up the edit within a minute. To check the remote loaded:

```sh
ssh -p 29418 cscott@gerrit.cscott.net replication list
```

Avoid `replication start --all` (or `start SDR`) once this is in place: it re-pushes every patchset ever made, closed changes included. It's harmless, since the next `cleanup.yml` run deletes them, but it sets off a test run per patchset.

## 3. GitHub: secret, ruleset, permissions

All under cscott/SDR → **Settings**.

1. **Actions → General → Workflow permissions:** choose "Read repository contents and packages permissions". Workflows that need more (only `cleanup.yml`) ask for it explicitly.
2. **Environments → New environment** named `gerrit-vote`. Under **Deployment branches and tags**, choose "Selected branches and tags" and add `main`.
3. In that environment, add the secret `GERRIT_CI_PASSWORD` with the credential from Gerrit step 2. Make sure no repository-level secret of that name exists.
4. **Rules → Rulesets → New branch ruleset** named `ci-protect`, targeting the default branch (`main`): turn on "Restrict updates" and "Restrict deletions", and add **Deploy keys** as a bypass actor.
5. **Rules → Rulesets → New tag ruleset** named `ci-protect-tag`, targeting all tags (`refs/tags/*`), with the same rules and bypass.

Environment branch restrictions are free on public repositories; on a private repository they need a paid plan.

## 4. Workflows

Commit all three under `.github/workflows/` in one change through Gerrit. `vote.yml` and `cleanup.yml` only take effect once they are on `main`. Match `java-version` to what the project needs.

### test.yml

```yaml
name: test
on:
  push:
    branches:
      - main
      - 'gerrit/changes/**'
  workflow_dispatch:

permissions:
  contents: read

jobs:
  ant-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'
      - run: ant -version || (sudo apt-get update && sudo apt-get install -y ant)
      - run: ant test
```

### vote.yml

```yaml
# Runs from main only (workflow_run always uses the default branch's copy),
# so a patchset can't edit this file or read the Gerrit credential.
name: vote
on:
  workflow_run:
    workflows: [test]
    types: [completed]
    branches: ['gerrit/changes/**']

permissions: {}

jobs:
  vote:
    runs-on: ubuntu-latest
    # Environment secret, restricted to the main branch in repo settings.
    environment: gerrit-vote
    steps:
      - name: Report result to Gerrit
        env:
          BRANCH: ${{ github.event.workflow_run.head_branch }}
          SHA: ${{ github.event.workflow_run.head_sha }}
          CONCLUSION: ${{ github.event.workflow_run.conclusion }}
          RUN_URL: ${{ github.event.workflow_run.html_url }}
          GERRIT_PASSWORD: ${{ secrets.GERRIT_CI_PASSWORD }}
        run: |
          set -euo pipefail
          # Branch is gerrit/changes/<NN>/<change>/<patchset>
          change=$(cut -d/ -f4 <<<"$BRANCH")
          [[ "$change" =~ ^[0-9]+$ && "$SHA" =~ ^[0-9a-f]{40}$ ]] || {
            echo "unexpected branch/sha: $BRANCH $SHA"; exit 1; }
          case "$CONCLUSION" in
            success) vote=1;  msg="GitHub Actions: ant test SUCCESS" ;;
            failure) vote=-1; msg="GitHub Actions: ant test FAILURE" ;;
            *) echo "conclusion=$CONCLUSION; not voting"; exit 0 ;;
          esac
          jq -n --argjson v "$vote" --arg m "$msg"$'\n\n'"$RUN_URL" \
             '{labels: {Verified: $v}, message: $m}' |
          curl -sSf -u "ci-bot:$GERRIT_PASSWORD" \
               -H 'Content-Type: application/json' --data @- \
               "https://gerrit.cscott.net/a/changes/SDR~$change/revisions/$SHA/review" \
               > /dev/null
```

### cleanup.yml

```yaml
# Deletes gerrit/changes/** branches for changes that are merged or abandoned.
name: cleanup-gerrit-branches
on:
  push:
    branches: [main]
  schedule:
    - cron: '17 4 * * *'      # daily backstop, e.g. for abandoned changes
  workflow_dispatch:

permissions:
  contents: write

jobs:
  cleanup:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - name: Delete branches of closed changes
        run: |
          set -euo pipefail
          git ls-remote --heads origin |
            sed -n 's#^[0-9a-f]*\trefs/heads/\(gerrit/changes/.*\)#\1#p' > branches
          [ -s branches ] || { echo "no gerrit branches"; exit 0; }

          cut -d/ -f4 branches | sort -un > changes
          query="project:SDR status:closed ($(sed 's/^/change:/' changes | paste -sd' ' | sed 's/ / OR /g'))"
          curl -sSf -G https://gerrit.cscott.net/changes/ \
               --data-urlencode "q=$query" --data-urlencode "n=500" |
            tail -n +2 | jq -r '.[]._number' > closed
          [ -s closed ] || { echo "no closed changes"; exit 0; }

          grep -E "^gerrit/changes/[0-9]+/($(paste -sd'|' closed))/" branches > doomed || true
          if [ -s doomed ]; then
            cat doomed
            xargs -n 50 git push --quiet origin --delete < doomed
          fi
```

## 5. Verify and troubleshoot

The change that adds the workflows is itself the first test: `test` runs on its patchset branch, but nobody votes, because `vote.yml` is not on `main` yet. After it merges:

1. Push any trivial change to `refs/for/main`.
2. Within a minute, `gerrit/changes/NN/<change>/1` appears on GitHub and a `test` run starts (Actions tab).
3. When it finishes, a `vote` run follows, and the change gets Verified ±1 from CI Bot with a link to the run.
4. Submit it. The push to `main` triggers `cleanup-gerrit-branches`, which deletes that change's branches.

| Symptom | Where to look | Likely cause |
| --- | --- | --- |
| No branch on GitHub | `/var/gerrit/site/logs/replication_log` | Remote not loaded (`replication list`), deploy key or `known_hosts` problem |
| `test` runs, `vote` never starts | Actions → vote | `vote.yml` not on `main`, or the workflow name in `workflows: [test]` doesn't match |
| `vote` waits or fails on environment | Actions → vote run | `gerrit-vote` not restricted to `main` correctly, or the secret is missing there |
| `vote` fails with 401 | Actions → vote log | Wrong `ci-bot` credential |
| `vote` fails with 403 or 400 | Actions → vote log | `ci-bot` lacks Label Verified on `refs/heads/*`, or the label isn't defined |
| Branches never cleaned up | Actions → cleanup-gerrit-branches | Gerrit not readable anonymously, or ruleset blocks `GITHUB_TOKEN` deletes (scope it to `main` only) |
| Replication of `main` rejected | `replication_log` | GitHub `main` diverged: something else pushed to it |

To retest a patchset, use **Re-run jobs** on its `test` run; the new result is voted again.
