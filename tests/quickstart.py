"""Compile the exact Gradle build and Java client shown in the English guide."""
from html import unescape
import os
from pathlib import Path
import re
import subprocess as sp
import tempfile

root = Path.cwd()
os.environ["KLD_HOME"] = str(root)
guide = Path("docs/guide.html").read_text()
section = guide.split('id="gradle"', 1)[1].split('id="modes"', 1)[0] + guide.split('id="test"', 1)[1].split('id="kmp"', 1)[0]
snippets = [unescape(s) for s in re.findall(r"<pre><code>(.*?)</code></pre>", section, re.S)]
with tempfile.TemporaryDirectory() as work:
    (Path(work) / "gradle.properties").write_text("kotlin.compiler.execution.strategy=in-process\norg.gradle.vfs.watch=false\n")
    for name, pos in [("settings.gradle.kts", 0), ("build.gradle.kts", 1),
                      ("src/main/kotlin/Numbers.kt", 2), ("Client.java", 4)]:
        path = Path(work) / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(snippets[pos])
    sp.run(["sh", "-ec", snippets[3]], cwd=work, check=True)
    result = sp.check_output(["sh", "-ec", snippets[5]], cwd=work, text=True)
    assert result.strip() == "42", result
    print("Guide client printed 42")
