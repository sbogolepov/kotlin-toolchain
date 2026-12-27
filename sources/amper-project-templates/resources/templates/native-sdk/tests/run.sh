#!/bin/sh
# Runs a compiled test: the first argument is the path to the program, and the rest are the arguments of the program.
# Programs for this target can run on Linux x64. Use an emulator for other targets, for example:
#   exec qemu-aarch64 -L /path/to/sysroot "$@"
exec "$@"
