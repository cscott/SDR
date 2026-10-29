fn main() {
    println!("cargo:rerun-if-changed=vendor");
    cc::Build::new()
        .file("vendor/tsf_shim.c")
        .include("vendor")
        .opt_level(3)
        .warnings(false)
        .compile("tsf");
}
