"""Package both agents built by build.sh into a ready-to-install mod."""
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
import os
import re
import subprocess
import sys

out = Path(sys.argv[1] if len(sys.argv) > 1 else 'out').resolve()
out.mkdir(parents=True, exist_ok=True)
os.chdir(Path(__file__).resolve().parent)
version = Path('fr.version.txt').read_text().strip()
number = r'(?:0|[1-9][0-9]*)'
if not re.fullmatch(rf'v{number}\.{number}\.{number}(?:-rc\.{number})?', version):
    sys.exit('Expected vMAJOR.MINOR.PATCH or vMAJOR.MINOR.PATCH-rc.N in fr.version.txt')


def agent(path):
    result = subprocess.run(['java', '-cp', path, 'com.genir.renderer.Version'],
                            capture_output=True, text=True)
    if result.returncode:
        sys.exit(f'Cannot read the version of {path}. Rebuild both agents.\n{result.stderr}')
    actual = result.stdout.strip()
    if actual != version:
        sys.exit(f'{path} reports {actual}, expected {version}. Rebuild both agents.')
    return Path(path).read_bytes()


name = 'FastRendering-' + version
files = {
    'README.txt': Path('INSTALL.txt').read_bytes(),
    'README.md': Path('README.md').read_bytes(),
    'INSTALL.txt': Path('INSTALL.txt').read_bytes(),
    'changelog.md': Path('changelog.md').read_bytes(),
    'tools/benchmark/README.md': Path('tools/benchmark/README.md').read_bytes(),
    'tools/benchmark/results.csv': Path('tools/benchmark/results.csv').read_bytes(),
    'LICENSE': Path('LICENSE').read_bytes(),
    'ASM-LICENSE.txt': Path('ASM-LICENSE.txt').read_bytes(),
    'Windows/fr.bat': Path('fr.bat').read_bytes(),
    'Windows/fr.exe': Path('executable/fr.exe').read_bytes(),
    'Windows/fr.readme.txt': Path('fr.readme.txt').read_bytes(),
    'Windows/fr.vmparams': Path('fr.vmparams').read_bytes(),
    'Windows/fr.jar': agent('out/starsector-core/fr.jar'),
    'Windows/fr.version.txt': version.encode(),
    'Linux/fr-linux.jar': agent('out/linux/fr.jar'),
    'Linux/fr.sh': Path('fr.sh').read_text(encoding='utf-8').encode('utf-8'),
}
params = files['Windows/fr.vmparams'].decode('ascii').replace('\r\n', '\n')
params = params.replace(r'-Djava.library.path=native\\windows',
                        '-Djava.library.path=./native/linux\n-Dcom.fs.starfarer.settings.linux=true')
params = params.replace('.paths.saves=../', '.paths.saves=./').replace(
    '.paths.screenshots=../', '.paths.screenshots=./').replace('.paths.mods=../', '.paths.mods=./')
params = params.replace('fr.jar', 'fr-linux.jar').replace(';', ':')
files['Linux/fr.linux.vmparams'] = params.encode('ascii')
with ZipFile(out / (name + '.zip'), 'x') as archive:
    for filename, contents in files.items():
        entry = ZipInfo(name + '/' + filename, (2000, 1, 1, 0, 0, 0))
        entry.create_system = 3
        entry.external_attr = (0o100755 if filename.endswith('.sh') else 0o100644) << 16
        archive.writestr(entry, contents, compress_type=ZIP_DEFLATED)
print(out / (name + '.zip'))
