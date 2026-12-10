import base64, json, time, urllib.request
items = ['They were playing football in the street.', 'Where is the train station?', 'I would like to buy a ticket to Marrakech.', 'Can I have a glass of water, please?']
res = []
for t in items:
    req = urllib.request.Request('http://localhost:8099/api/translator/translate', data=json.dumps({'text': t}).encode(), headers={'Content-Type': 'application/json', 'Authorization': 'Basic ' + base64.b64encode(b'darija:darija123').decode()})
    j = json.loads(urllib.request.urlopen(req, timeout=90).read().decode())
    res.append({'en': t, 'ar': j['translation'], 'provider': j['provider'], 'model': j['model'], 'translated': j['translated'], 'fallback': j['fallback'], 'ms': j['latencyMs']})
    time.sleep(5)
open('tmp_final.json','w',encoding='utf-8').write(json.dumps(res, ensure_ascii=False, indent=1))