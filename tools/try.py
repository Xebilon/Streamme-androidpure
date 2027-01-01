import urllib.request,urllib.parse,gzip,json,time,collections,datetime,sys
UA={'User-Agent':'StreamMe film list (https://github.com/Xebilon/Streamme-androidpure)'}
P='''PREFIX wdt: <http://www.wikidata.org/prop/direct/> PREFIX wd: <http://www.wikidata.org/entity/> PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> PREFIX wikibase: <http://wikiba.se/ontology#> PREFIX schema: <http://schema.org/> '''
def q(name,s):
    for base in ('https://qlever.dev/api/wikidata','https://qlever.cs.uni-freiburg.de/api/wikidata'):
        try:
            t=time.time(); r=urllib.request.Request(base,data=urllib.parse.urlencode({'query':P+s}).encode(),headers={**UA,'Accept':'text/tab-separated-values'})
            b=urllib.request.urlopen(r,timeout=300).read().decode(); l=b.split('\n')[1:]; l=[x.split('\t') for x in l if x]
            print(name,base[:22],len(l),'rows',len(b)//1000,'kB',round(time.time()-t,1),'s',l[:3],flush=True); return l
        except Exception as e: print(name,base,repr(e),getattr(e,'read',lambda:b'')()[:600],flush=True)
    return []
ids=q('tmdb','SELECT ?f ?t WHERE { ?f wdt:P4947 ?t }')
F={a:b.strip('"') for a,b in ids}
q('films without tmdb','SELECT (COUNT(DISTINCT ?f) AS ?n) WHERE { ?f wdt:P31/wdt:P279* wd:Q11424 }')
g=q('genre','SELECT ?f ?g WHERE { ?f wdt:P4947 ?t . ?f wdt:P136 ?g }')
gl=q('genre labels','SELECT DISTINCT ?g ?l WHERE { ?f wdt:P4947 ?t . ?f wdt:P136 ?g . ?g rdfs:label ?l . FILTER(LANG(?l)="en") }')
y=q('year','SELECT ?f (MIN(YEAR(?d)) AS ?y) WHERE { ?f wdt:P4947 ?t . ?f wdt:P577 ?d } GROUP BY ?f')
d=q('minutes','SELECT ?f ?m WHERE { ?f wdt:P4947 ?t . ?f wdt:P2047 ?m }')
di=q('director','SELECT ?f ?p WHERE { ?f wdt:P4947 ?t . ?f wdt:P57 ?p }')
c=q('cast','SELECT ?f ?p ?n WHERE { ?f wdt:P4947 ?t . ?f wdt:P161 ?p . ?p wikibase:sitelinks ?n }')
pn=q('people names','SELECT DISTINCT ?p ?l WHERE { ?f wdt:P4947 ?t . ?f (wdt:P161|wdt:P57) ?p . ?p rdfs:label ?l . FILTER(LANG(?l)="en" || LANG(?l)="mul") }')
n=q('titles','SELECT ?f ?l WHERE { ?f wdt:P4947 ?t . ?f rdfs:label ?l . FILTER(LANG(?l) IN ("en","mul","sv","da","nb","de","fr","es","it")) }')
o=q('original','SELECT ?f ?l WHERE { ?f wdt:P4947 ?t . ?f wdt:P1476 ?l }')
s=q('sitelinks','SELECT ?f ?n WHERE { ?f wdt:P4947 ?t . ?f wikibase:sitelinks ?n }')
gn={a:b for a,b in gl}; cnt=collections.Counter(gn.get(b,b) for a,b in g); print('GENRES',cnt.most_common(90))
G=collections.defaultdict(set)
for a,b in g: G[a].add(b)
have={}
Y=dict((a,b) for a,b in y); D={a for a,b in d}; DI={a for a,b in di}; C={r[0] for r in c}
for f,t in F.items(): have[t]=(f in G,f in Y,f in D,f in DI,f in C)
for back in range(1,6):
    day=datetime.date.today()-datetime.timedelta(days=back)
    try:
        b=gzip.decompress(urllib.request.urlopen(urllib.request.Request(day.strftime('https://files.tmdb.org/p/exports/movie_ids_%m_%d_%Y.json.gz'),headers=UA),timeout=120).read()); break
    except Exception as e: print(day,e)
L=[json.loads(x) for x in b.decode().split('\n') if x]; L.sort(key=lambda x:-x['popularity']); print('tmdb',len(L),L[:2])
at=0
for top in (1000,5000,10000,20000,40000,60000,100000,200000):
    l=[str(x['id']) for x in L[:top]]; h=[have[i] for i in l if i in have]; band=[have[i] for i in l[at:] if i in have]
    print('TOP',top,'found',round(100*len(h)/top),'% band',round(100*len(band)/(top-at)),'% | genre,year,minutes,director,cast of all:',[round(100*sum(x[k] for x in h)/top) for k in range(5)],flush=True); at=top
