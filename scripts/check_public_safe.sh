#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
python3 - <<'PY'
from pathlib import Path
import re,sys
bad=[]
mac=re.compile(r'(?i)(?<![a-f0-9:-])(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}(?![a-f0-9:-])')
vin=re.compile(r'\b(?=[A-HJ-NPR-Z0-9]{17}\b)(?=[A-Z0-9]*[0-9])(?=[A-Z0-9]*[A-Z])[A-HJ-NPR-Z0-9]{17}\b')
fixture=re.compile(r'(?i)(?:00:00:00:00:00:0[012]|00:11:22:33:44:(?:0[1-4]|55|66|99)|0[0]:12:34:56:78:9a|0[1]:00:5e:00:00:fb|02:00:00:00:00:0[012]|0[2]:03:04:05:06:07|1[2]:34:56:78:9a:bc|[a]a:bb:cc:dd:ee:ff|[d]a:12:34:56:78:9a|[f]f:ff:ff:ff:ff:ff)')
key=re.compile(r'(?i)-----BEGIN (?:[A-Z0-9 ]+ )?(?:PRIVATE KEY|CERTIFICATE|PUBLIC KEY)-----[ \t]*[\r\n]|\b(?:ghp_|github_pat_|AKIA)[a-z0-9_]{16,}|(?:password|passwd|device_pin|device_sn|serialnumber|device_id)\s*[:=]\s*["\x27]?[a-z0-9_-]*\d{4,}\b|/U[s]ers/[^/]+/|T3113C-platform-\d{6}/')
n=0
for p in Path('.').rglob('*'):
 if p.parts[0]=='.git' and not p.is_symlink():continue
 if '.apk.' in p.name.lower() or p.name.lower().startswith('.env') or p.is_symlink() or any(x.lower() in {'keys','keys_backup','.private','.git'} for x in p.parts) or p.name in {'update-binary','local.properties','.env'} or p.suffix.lower()[1:] in 'pcap pcapng idsig log p8 heic mobileconfig apk aab so img bin dex vdex odex ko jar zip gz tar exe dll p12 jks keystore pem key der suf dmxp pk8 crt cer pfx aar apks xapk rar 7z bz2 xz tgz iso dat br pcm png jpg jpeg gif webp pdf class pyc p7b p7s csr mobileprovision'.split():
  bad.append((p,'禁止的路径'));continue
 if p.is_dir():continue
 n+=1
 try:
  if not p.is_file():raise ValueError()
  s=p.read_bytes().decode()
  if any(ord(c)<32 and c not in '\t\n\r\f' for c in s):raise ValueError()
 except ValueError:bad.append((p,'非文本'));continue
 s=str(p)+'\n'+s
 if p.name=='Iap2WirelessControlClientTest.kt' and 'test' in p.parts:s=s.replace('serialNumber = "012'+'3456"','')
 if re.search(r'(?im)^\s*-{5}BEGIN (?:[A-Z0-9 ]+ )?(?:PRIVATE KEY|CERTIFICATE|PUBLIC KEY)-{5}',s):bad.append((p,'PEM'))
 if p.name=='PairSetup.kt':s=s.replace('fixed P'+'IN "3939"', 'fixed protocol value')
 if p.name=='CarPlayBonjourTest.kt':s=s.replace('AirPlay-Receiver-Device-ID: 020000'+'000002', 'fixture')
 if key.search(s) or re.search(r'(?i)(?<![a-z0-9-])0[2][a-f0-9]{10}\b|(?:车机序列号|设备唯一号|DEVICE_SN|DEVICE_PIN|\bVIN\b|\bPIN\b)[\s:=：`"\x27]{1,8}(?:[a-f0-9]{10,18}|\d{4,8})\b',s):bad.append((p,'敏感内容'))
 if vin.search(s) or any(p.suffix!='.kt' or not fixture.fullmatch(m) for m in mac.findall(s)):bad.append((p,'VIN/MAC'))
for p,why in bad:print('FAIL',p,why)
print(Path.cwd().name,n,'files',len(bad),'findings', 'FAIL' if bad else 'PASS')
sys.exit(bool(bad))
PY
