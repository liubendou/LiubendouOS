# VHS Demo Tape for LiubendouOS (https://github.com/charmbracelet/vhs)
# Usage: vhs assets/demo.tape
Output docs/previews/cli_demo.gif

Set FontSize 16
Set Width 1100
Set Height 560
Set Theme "Catppuccin Mocha"
Set Padding 20

Type "# 1. Build universal Android hardening module in one command"
Enter
Sleep 500ms
Type "python3 tools/package_module.py --yes --json"
Enter
Sleep 2500ms

Type "# 2. Verify footprint, POSIX shell safety & RFC 7845 Opus audio"
Enter
Sleep 500ms
Type "python3 benchmarks/run_benchmarks.py --json"
Enter
Sleep 2500ms

Type "# 3. Probe connected Android phone (Magisk / KernelSU / APatch)"
Enter
Sleep 500ms
Type "python3 tools/deploy_assistant.py --probe --json"
Enter
Sleep 2500ms
