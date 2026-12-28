"""Collect release dependency sources and upstream notices for the GPL corresponding-source package.
Usage: python3 tools/collect_runtime_sources.py build/runtime-inventory.txt path/to/dependencies
"""
import concurrent.futures,io,json,sys,urllib.request,urllib.error,zipfile
from pathlib import Path
rows=sorted(set(s[8:].strip() for s in Path(sys.argv[1]).read_text().splitlines() if s.startswith("RUNTIME ")))
dest=Path(sys.argv[2]);dest.mkdir(parents=True,exist_ok=True)
def collect(coord):
    g,a,v=coord.split(':');prefix='https://dl.google.com/dl/android/maven2/' if g.startswith(('androidx.','com.android.','com.google.android.material')) else 'https://repo.maven.apache.org/maven2/'
    root=prefix+g.replace('.','/')+'/'+a+'/'+v+'/'+a+'-'+v
    record={'coordinate':coord,'sources':root+'-sources.jar','pom':root+'.pom'}
    sub=dest/g/a/v;sub.mkdir(parents=True,exist_ok=True)
    for suffix in ('.pom','-sources.jar'):
        filename=sub/(a+'-'+v+suffix)
        if filename.exists():continue
        try:
            with urllib.request.urlopen(root+suffix,timeout=20) as r:content=r.read()
            if suffix.endswith('jar'):assert zipfile.is_zipfile(io.BytesIO(content))
            filename.write_bytes(content)
        except Exception as err:record['missing'+suffix]=getattr(err,'code',type(err).__name__)
    cache=Path('/workspace/library-files/niteowl-beta-build/gradle-cache/caches/modules-2/files-2.1')/g/a/v
    for artifact in cache.glob('*/*'):
        if artifact.suffix not in ('.aar','.jar') or not zipfile.is_zipfile(artifact):continue
        with zipfile.ZipFile(artifact) as z:
            for n in z.namelist():
                base=n.split('/')[-1]
                if base and ('licen' in base.lower() or 'notice' in base.lower() or 'copying' in base.lower()) and not base.endswith('.class'):
                    (sub/('upstream-'+base)).write_bytes(z.read(n))
    return record
with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool: records=list(pool.map(collect,rows))
(dest/'inventory.json').write_text(json.dumps(records,indent=2)+'\n')
print(len(records),'components;',[(r['coordinate'],[k for k in r if k.startswith('missing')]) for r in records if any(k.startswith('missing') for k in r)])

