fn main() {
    println!("cargo:rerun-if-changed=vendor");
    cc::Build::new()
        .file("vendor/tsf_shim.c")
        .include("vendor")
        .opt_level(3)
        .warnings(false)
        .compile("tsf");
    let mut stretch = cc::Build::new();
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        // Inside our library, so there is no libc++_shared.so to ship.
        stretch.cpp_link_stdlib("c++_static");
        println!("cargo:rustc-link-lib=c++abi");
    }
    stretch
        .cpp(true)
        .std("c++14")
        .file("vendor/stretch_shim.cpp")
        .include("vendor/signalsmith")
        .opt_level(3)
        .warnings(false)
        .compile("sdrstretch");
}
