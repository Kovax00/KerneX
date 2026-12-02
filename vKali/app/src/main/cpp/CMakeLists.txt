cmake_minimum_required(VERSION 3.22.1)
project("kaliterm_pty" LANGUAGES CXX)

add_library(kaliterm_pty SHARED
    kaliterm_pty.cpp
)

target_compile_options(kaliterm_pty PRIVATE
    -O2
    -Wall
    -Wextra
)

target_link_options(kaliterm_pty PRIVATE
    -Wl,-z,max-page-size=16384
)

find_library(log-lib log)
target_link_libraries(kaliterm_pty
    ${log-lib}
)
