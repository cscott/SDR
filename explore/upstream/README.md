# Upstream drafts

Drafts from the doctest snapshot PoC (`../rust-doctest-snapshots/`). None
of these has been posted.

| File | For |
|---|---|
| `insta-issue.md` | New issue on mitsuhiko/insta: snapshots in edition 2024 merged doctests are lost. |
| `insta-pr.md` | PR description for the fix. Fill in the issue number first. |
| `insta-0001-recognize-edition-2024-merged-doctests.patch` | The fix, `git format-patch` against insta master 0e17c7a. Apply with `git am`. |
| `rust-73469-comment.md` | Comment on rust-lang/rust#73469 (`line!()` and panic locations in doctests). Fill in the insta issue number. |

Order: file the insta issue, open the PR (it says "Fixes #NNN"), then post
the rustc comment, which links the insta issue.

The commit message in the patch ends with a Co-Authored-By line for Claude;
drop it with `git commit --amend` if you'd rather not.
