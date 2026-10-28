<!-- Draft comment for https://github.com/rust-lang/rust/issues/73469 -- not yet posted. -->

This still happens in 1.96.1, and it affects `line!()` as well as panic
locations. That matters to snapshot-testing crates: `insta` and `expect-test`
use `file!()`/`line!()` to find the assertion they rewrite. Both have given up
on doctests (mitsuhiko/insta#272, #339), and `expect-test`'s `UPDATE_EXPECT=1`
looks at the wrong line of `src/lib.rs`.

Since #164849 just made rustdoc's own doctest line numbers reliable (thanks
@Urgau, @GuillaumeGomez), maybe it's a good time to look at this one again.

I don't think it needs a `#[line]` attribute. rustc already knows the offset:
rustdoc passes it in `UNSTABLE_RUSTDOC_TEST_LINE` and the file name becomes
`FileName::DocTest(path, offset)`. Diagnostics apply it with
`SourceMap::doctest_offset_line`, so a compile error in a doctest points at
the right line of `src/lib.rs`. `file!()` uses the mapped name too. But
`expand_line` (`line!()`) and `TyCtxt::span_as_caller_location` (panics,
`#[track_caller]`) take `lookup_char_pos(..).line` as is. So `file!()` and `line!()` together name a
line of `src/lib.rs` that is off by however much the doctest is from the top
of the file.

Repro (rustc 1.96.1):

```rust
//! ```
//! println!("{}:{}", file!(), line!()); // src/lib.rs:2
//! panic!(); // src/lib.rs:3
//! ```
//!
//! ```standalone_crate
//! println!("{}:{}", file!(), line!()); // src/lib.rs:7
//! panic!(); // src/lib.rs:8
//! ```
```

`edition = "2021"`, `cargo test --doc`:

```
src/lib.rs:3
thread 'main' panicked at src/lib.rs:4:1:
src/lib.rs:3
thread 'main' panicked at src/lib.rs:4:1:
```

Both doctests report the same lines (snippet line plus the 2 lines of
`#![allow(unused)]` / `fn main() {` preamble) wherever they are in the file.
A compile error on line 6 of the same file is reported as `src/lib.rs:6:14`.

`edition = "2024"`: the `standalone_crate` doctest is the same as above. The
merged one reports the temporary bundle:

```
$TMPDIR/rustdoctestmECxZv/doctest_bundle_2024.rs:6
thread 'main' panicked at $TMPDIR/rustdoctestmECxZv/doctest_bundle_2024.rs:7:1:
```

So under 2024 even `file!()` no longer names the source file. (insta also
used to detect doctests by the `rust_out::main::_doctest` function name, and
lost its "can't update inline snapshots in doctests" warning as a result;
that part is mitsuhiko/insta#NNN.)

Would a PR that applies `doctest_offset_line` in `expand_line` and
`span_as_caller_location`, for standalone doctests, be welcome? Merged doctests look
harder: does the bundle keep enough span information to map each
`__doctest_N` back to its fence, now that #164849 records it?
