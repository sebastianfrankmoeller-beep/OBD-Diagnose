#!/usr/bin/env python3
"""Wandelt OBDb-Signalsets (CC BY-SA 4.0, https://github.com/OBDb) in eingebaute
DDT4All-kompatible JSON-Dateien für die App um.
Aufruf: python3 tools/obdb_convert.py <ordner mit renault-trafic und renault Klonen>"""
import json, math, os, sys
sys.path.insert(0, os.path.dirname(__file__))
from obdb_filter import collect

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'app', 'src', 'main', 'assets', 'builtin')
DE = dict(l.rstrip('\n').split('=', 1) for l in open(os.path.join(HERE, 'obdb_de.txt'), encoding='utf-8') if '=' in l)
ECUS = {  # tx: (rx, Adresse, Name)
    '7E0': ('7E8', '7A', 'Motorsteuerung'), '740': ('760', '01', 'ABS/ESP'), '752': ('772', '2C', 'Airbag'),
    '745': ('765', '26', 'UCH Bordnetz'), '743': ('763', '51', 'Kombiinstrument'), '744': ('764', '29', 'Klimaanlage'),
    '711': ('731', '1A', 'Zusatzheizung'), '742': ('762', '04', 'Servolenkung'), '74E': ('76E', '0E', 'Einparkhilfe'),
    '758': ('778', '08', 'Reifendruck'), '712': ('732', '13', 'Audio'), '747': ('767', '58', 'Navigation'),
    '74D': ('76D', '27', 'USM/UPC'), '750': ('770', '0F', 'HFCK'),
}
UNITS = {'volts': 'V', 'millivolts': 'mV', 'percent': '%', 'celsius': '°C', 'rpm': '1/min', 'kilometers': 'km',
         'kilometersPerHour': 'km/h', 'bars': 'bar', 'newtonMeters': 'Nm', 'amps': 'A', 'milliamps': 'mA',
         'degrees': '°', 'meters': 'm', 'seconds': 's', 'gravity': 'g', 'kilopascal': 'kPa', 'milliseconds': 'ms',
         'watts': 'W', 'liters': 'l', 'ohms': 'Ω', 'millimeters': 'mm', 'kilowattHours': 'kWh', 'kilowatts': 'kW',
         'gramsPerSecond': 'g/s', 'miles': 'mi', 'hours': 'h', 'minutes': 'min', 'hertz': 'Hz'}
MAPDE = {'None': 'Keine', 'Alert': 'Alarm', 'Warning': 'Warnung'}

def decimals(f):
    mul, div, add = f.get('mul', 1), f.get('div', 1), f.get('add', 0)
    if div == 1 and float(mul).is_integer() and float(add).is_integer(): return 0
    return max(1, min(3, round(math.log10(div)) if div > 1 else 2))

def main(src):
    os.makedirs(OUT, exist_ok=True)
    for f in os.listdir(OUT): os.remove(os.path.join(OUT, f))
    ecus = {}
    for source, c in collect_from(src):
        tx = c['hdr']
        e = ecus.setdefault(tx, {'requests': [], 'data': {}})
        svc, ident = next(iter(c['cmd'].items()))
        sent = svc + ident
        head = 1 + len(ident) // 2  # Antwort: Service+0x40, Kennung
        items = {}
        for s in c['signals']:
            f = s['fmt']
            name = DE.get(s['name'], s['name'])
            base, k = name, 2
            while name in e['data'] or name in items:
                name = f'{base} ({k})'; k += 1
            bits = f['len']; bix = f.get('bix', 0)
            d = {'bitscount': bits, 'comment': ('OBDb Renault Trafic' if source == 'trafic' else 'OBDb Renault allgemein (am Trafic ungeprüft)')}
            unit = f.get('unit')
            if 'map' in f:
                d['lists'] = {k2: MAPDE.get(v['description'], v['description']) for k2, v in f['map'].items()}
            elif unit == 'offon' or (bits == 1 and unit in ('scalar', None)):
                d['lists'] = {'0': 'Aus', '1': 'Ein'} if unit == 'offon' else {'0': 'Nein', '1': 'Ja'}
            elif unit == 'noyes':
                d['lists'] = {'0': 'Nein', '1': 'Ja'}
            else:
                mul, div, add = f.get('mul', 1), f.get('div', 1), f.get('add', 0)
                d.update(scaled=True, step=mul, divideby=div, offset=add * div, unit=UNITS.get(unit, ''))
                dec = decimals(f)
                d['format'] = '0' if dec == 0 else '0.' + '0' * dec
                if f.get('sign') and bits in (8, 16, 32):
                    d['signed'] = True; d['bytescount'] = bits // 8
            e['data'][name] = d
            items[name] = {'firstbyte': head + 1 + bix // 8, 'bitoffset': bix % 8}
        nm = [n for n in items]
        rname = nm[0] if len(nm) == 1 else ', '.join(nm[:3]) + (f' und {len(nm) - 3} weitere' if len(nm) > 3 else '')
        if source != 'trafic': rname += ' (ungeprüft)'
        base, k = rname, 2
        while any(r['name'] == rname for r in e['requests']):
            rname = f'{base} [{k}]'; k += 1
        minbytes = max(v['firstbyte'] - 1 + math.ceil((e['data'][n]['bitscount'] + v['bitoffset']) / 8) for n, v in items.items())
        e['requests'].append({'name': rname, 'sentbytes': sent, 'minbytes': minbytes,
                              'receivebyte_dataitems': items, 'sendbyte_dataitems': {}})
    index = []
    for tx, e in sorted(ecus.items()):
        rx, addr, name = ECUS[tx]
        doc = {'ecuname': f'{name} (eingebaut, OBDb)', 'endian': 'Big',
               'obd': {'protocol': 'CAN', 'send_id': tx, 'recv_id': rx, 'funcaddr': addr},
               'requests': e['requests'], 'data': e['data'],
               'license': 'Daten: OBDb (https://github.com/OBDb), CC BY-SA 4.0, übersetzt und umgewandelt'}
        fn = f'builtin_{tx}.json'
        json.dump(doc, open(os.path.join(OUT, fn), 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
        index.append({'id': fn, 'ecuName': doc['ecuname'], 'address': addr, 'sendId': tx, 'recvId': rx,
                      'protocol': 'CAN', 'reads': len(e['requests']), 'writes': 0})
        print(tx, name, len(e['requests']), 'Abfragen', len(e['data']), 'Werte')
    json.dump(index, open(os.path.join(OUT, 'index.json'), 'w', encoding='utf-8'), ensure_ascii=False)

def collect_from(src):
    os.chdir(src)
    import obdb_filter
    obdb_filter.SRC = src
    return obdb_filter.collect()

if __name__ == '__main__':
    main(os.path.abspath(sys.argv[1]))
