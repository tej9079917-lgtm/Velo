#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
#![deny(warnings)]
#![forbid(unsafe_code)]

fn main() {
    velo_windows_lib::run();
}
