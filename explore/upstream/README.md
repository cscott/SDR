# Upstream drafts

Drafts from the doctest snapshot PoC (`../rust-doctest-snapshots/`).

| File | For | Status |
|---|---|---|
| `insta-issue.md` | Issue on mitsuhiko/insta: snapshots in edition 2024 merged doctests are lost. | Filed: [insta#956] |
| `insta-pr.md` | PR description for the fix. | Opened: [insta#957] |
| `insta-0001-recognize-edition-2024-merged-doctests.patch` | The fix, `git format-patch` against insta master 0e17c7a. | In [insta#957] |
| `rust-73469-comment.md` | Comment on rust-lang/rust#73469 (`line!()` and panic locations in doctests). | Posted |

## rust-lang/rust and LLM-written text

rust-lang/rust's `AGENTS.md` (which summarizes the Rust project's
[LLM usage policy]) bans LLM-written public comments, issue bodies and PR
descriptions. It bans LLM-written compiler changes unless a named person has
agreed in advance to review them. It bans changes to code that computes
constants or generated code, which `span_as_caller_location` does, and asks
for such questions to go to the [#llm-mentoring Zulip]. I only read this when
asked to write the `line!()` fix, after the comment above had been drafted
and posted. No rustc patch was written.

[insta#956]: https://github.com/mitsuhiko/insta/issues/956
[insta#957]: https://github.com/mitsuhiko/insta/pull/957
[LLM usage policy]: https://forge.rust-lang.org/policies/llm-usage.html
[#llm-mentoring Zulip]: https://rust-lang.zulipchat.com/#narrow/channel/606558-llm-mentoring/
