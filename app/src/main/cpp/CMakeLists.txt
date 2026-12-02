cmake_minimum_required(VERSION 3.22.1)
project("debterm_pty" LANGUAGES CXX)

add_library(debterm_pty SHARED
    debterm_pty.cpp
)

target_compile_options(debterm_pty PRIVATE
    -O2
    -Wall
    -Wextra
)

target_link_options(debterm_pty PRIVATE
    -Wl,-z,max-page-size=16384
)

find_library(log-lib log)
target_link_libraries(debterm_pty
    ${log-lib}
)
