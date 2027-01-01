# SPDX-License-Identifier: GPL-3.0-only
"""Run only on the pinned Xiph sources unpacked in build/rnnoise/native."""
from pathlib import Path
import re
import sys

source = Path('src/denoise.c')
text = source.read_text()
# Unlike the file loader, the pinned buffer loader leaves the FILE* consumed by
# rnnoise_model_free unset. Initialise the whole object before handing it to JNI.
before = '  model = malloc(sizeof(*model));\n  model->blob = NULL;'
after = '  model = calloc(1, sizeof(*model));\n  if (!model) return NULL;'
state = '  st = malloc(rnnoise_get_size());'
if text.count(before) != 1 or text.count(state) != 1:
    raise ValueError('Unexpected RNNoise source revision')
source.write_text(text.replace(before, after).replace(state, state + '\n  if (!st) return NULL;'))

# Preserve the component notices alongside the project-wide COPYING.
notices = {}
for path in sorted([*Path('include').rglob('*.h'), *Path('src').rglob('*.h'), *Path('src').rglob('*.c')]):
    if path.name.startswith('rnnoise_data'):
        continue
    leading = re.match(r'(?:\s*/\*.*?\*/)+', path.read_text(), re.DOTALL)
    if leading and 'copyright' in leading[0].lower():
        notices.setdefault(leading[0].strip(), []).append(str(path))
with Path(sys.argv[1]).open('w', encoding='utf-8') as out:
    out.write(Path('COPYING').read_text())
    for notice, files in notices.items():
        out.write('\n' + ', '.join(files) + '\n' + notice + '\n')

# The model is already pinned, but building the tensor table can still fail on
# a memory-constrained device. Let rnnoise_init report failure to the caller.
parser = Path('src/parse_lpcnet_weights.c')
text = parser.read_text()
allocate = '  *list = calloc(capacity*sizeof(WeightArray), 1);'
grow = '        *list = realloc(*list, capacity*sizeof(WeightArray));'
if text.count(allocate) != 1 or text.count(grow) != 1:
    raise ValueError('Unexpected RNNoise weight parser revision')
parser.write_text(text.replace(allocate, allocate + '\n  if (!*list) return -1;').replace(grow, '''        WeightArray *larger = realloc(*list, capacity*sizeof(WeightArray));
        if (!larger) {
          free(*list);
          *list = NULL;
          return -1;
        }
        *list = larger;'''))
