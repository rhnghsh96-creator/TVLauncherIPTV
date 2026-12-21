# ShellMain is started by class name through app_process: it stays whole. The manifest and layouts name the rest,
# and the build keeps those by itself. Names are kept (no obfuscation) so a log's stack trace still reads.
-keep class com.gathin.tvhome.ShellMain { *; }
-dontobfuscate
