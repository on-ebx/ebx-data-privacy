#!/usr/bin/env python3
"""Reads the articles of a legislation.gov.uk text into rows for /root/RegulationArticle.

  legislation_gov_uk.py <regulation code> <base URL> <cache dir> > articles.json

Base URLs: EU GDPR as adopted = https://www.legislation.gov.uk/eur/2016/679/adopted ;
UK GDPR as in force = https://www.legislation.gov.uk/eur/2016/679 . The list of articles comes from the
text's contents (so inserted articles such as 12A or 22A are found); each article is fetched once into the
cache dir (downloaded data, never executed). Three levels: article, paragraph, point, linked by parentCode.
"""
import json, os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

NS = {'l': 'http://www.legislation.gov.uk/namespaces/legislation'}
regulation, base, cache = sys.argv[1], sys.argv[2].rstrip('/'), sys.argv[3]
os.makedirs(cache, exist_ok=True)


def fetch(url, name):
    path = os.path.join(cache, name)
    if not os.path.exists(path):
        # curl verifies TLS with the system trust store (a python.org build of Python ships none)
        subprocess.run(['curl', '-sfL', '-m', '60', '-A', 'ebx-privacy seed', '-o', path, url], check=True)
        time.sleep(0.3)
    return ET.parse(path).getroot()


def text_of(element):
    return re.sub(r'\s+', ' ', ''.join(element.itertext())).strip()


def own_text(para):
    """The text of a P1para / P2para / P3para without its nested points."""
    return ' '.join(text_of(t) for t in para.findall('l:Text', NS))


def number(element):
    n = element.find('l:Pnumber', NS)
    return text_of(n) if n is not None else ''


def points_of(para):
    """(number, text) of the points of a block: P3 elements, or the items of an ordered list."""
    points = []
    for p3 in para.findall('l:P3', NS):
        body = p3.find('l:P3para', NS)
        points.append((number(p3), text_of(body if body is not None else p3)))
    for lst in para.findall('l:OrderedList', NS) + para.findall('l:UnorderedList', NS):
        for i, item in enumerate(lst.findall('l:ListItem', NS), 1):
            points.append(((item.get('NumberOverride') or str(i)).strip('()'), text_of(item)))
    return points


def article_numbers():
    suffix = '/adopted' if base.endswith('/adopted') else ''
    root_url = base[:-len('/adopted')] if suffix else base
    contents = fetch(f'{root_url}/contents{suffix}/data.xml', 'contents.xml')
    found = []
    for item in contents.iter('{%s}ContentsItem' % NS['l']):
        # 'article-8ZA', and the official identifier of UK Art. 12A really ends with a dot ('article-12A.')
        m = re.search(r'article-(\d+[A-Z]*)(\.?)$', item.get('ContentRef', ''))
        if m and (m.group(1), m.group(1) + m.group(2)) not in found:
            found.append((m.group(1), m.group(1) + m.group(2)))
    return found


def rows():
    out, order = [], 0
    suffix = '/adopted' if base.endswith('/adopted') else ''
    root_url = base[:-len('/adopted')] if suffix else base
    for n, segment in article_numbers():
        url = f'{root_url}/article/{segment}{suffix}'
        doc = fetch(url + '/data.xml', f'article-{n}.xml')
        group = doc.find('.//l:P1group', NS)
        p1 = doc.find('.//l:P1', NS)
        if p1 is None:
            continue   # repealed or omitted article
        title = text_of(group.find('l:Title', NS)) if group is not None and group.find('l:Title', NS) is not None else ''
        code = f'Art.{n}'
        lines, children = [], []
        for p1para in p1.findall('l:P1para', NS):   # an article may hold several blocks (Art. 4: intro, then a list)
            if own_text(p1para):
                lines.append(own_text(p1para))
            for p2 in p1para.findall('l:P2', NS):
                pn = number(p2)
                para = p2.find('l:P2para', NS)
                ptext = own_text(para) if para is not None else ''
                points = points_of(para) if para is not None else []
                full = ptext + ''.join(f'\n({q}) {t}' for q, t in points)
                lines.append(f'{pn}. {full}')
                children.append((f'{code}({pn})', full, points))
            for qn, qtext in points_of(p1para):   # points directly under the article (the definitions of Art. 4)
                lines.append(f'({qn}) {qtext}')
                children.append((f'{code}({qn})', qtext, []))
        order += 1
        out.append({'regulation': regulation, 'code': code, 'label': f'Article {n} — {title}' if title else f'Article {n}',
                    'text': '\n'.join(lines), 'parentCode': None, 'sortOrder': order, 'sourceUrl': url})
        for pcode, ptext, points in children:
            order += 1
            out.append({'regulation': regulation, 'code': pcode, 'label': pcode, 'text': ptext, 'parentCode': code,
                        'sortOrder': order, 'sourceUrl': url})
            for qn, qtext in points:
                order += 1
                out.append({'regulation': regulation, 'code': f'{pcode}({qn})', 'label': f'{pcode}({qn})', 'text': qtext,
                            'parentCode': pcode, 'sortOrder': order, 'sourceUrl': url})
    return out


if __name__ == '__main__':
    result = rows()
    json.dump(result, sys.stdout, ensure_ascii=False)
    print(f'\n{regulation}: {sum(1 for r in result if r["parentCode"] is None)} articles, {len(result)} rows', file=sys.stderr)
