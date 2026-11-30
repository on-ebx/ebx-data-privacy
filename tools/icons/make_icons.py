#!/usr/bin/env python3
"""Writes the perspective icons of ebx-privacy (16x16 flat SVGs, three tones of one hue per section) and the logo.

  make_icons.py <webapp dir>   -> <webapp dir>/www/icons/*.svg and www/logo-privacy.svg

Same style as the other modules' perspectives (ebx-pim): no background, one hue per menu section.
"""
import os, sys

HUES = {   # dark, mid, light
    'register': ('#3730a3', '#4f46e5', '#a5b4fc'),
    'persons': ('#115e59', '#0d9488', '#5eead4'),
    'requests': ('#92400e', '#d97706', '#fcd34d'),
    'holds': ('#991b1b', '#dc2626', '#fca5a5'),
    'domains': ('#1e40af', '#2563eb', '#93c5fd'),
    'reference': ('#6b21a8', '#9333ea', '#d8b4fe'),
    'pilot': ('#0f766e', '#14b8a6', '#99f6e4'),
    'demo': ('#9d174d', '#db2777', '#f9a8d4'),
    'kyc': ('#1e3a5f', '#0369a1', '#7dd3fc'),
}

# glyphs: functions of (dark, mid, light) -> SVG body
G = {
    'clipboard': lambda d, m, l: f'<rect x="2.5" y="2.5" width="11" height="12.5" rx="1.5" fill="{m}"/><rect x="5" y="1" width="6" height="3" rx="1" fill="{d}"/><rect x="4.5" y="6.5" width="7" height="1.4" rx=".7" fill="{l}"/><rect x="4.5" y="9.2" width="7" height="1.4" rx=".7" fill="{l}"/><rect x="4.5" y="11.9" width="4.5" height="1.4" rx=".7" fill="{l}"/>',
    'target': lambda d, m, l: f'<circle cx="8" cy="8" r="7" fill="{l}"/><circle cx="8" cy="8" r="4.7" fill="{m}"/><circle cx="8" cy="8" r="2.3" fill="{d}"/>',
    'transfer': lambda d, m, l: f'<rect x="1" y="4" width="5" height="8" rx="1.2" fill="{m}"/><rect x="10" y="4" width="5" height="8" rx="1.2" fill="{l}"/><path d="M6.5 8h3.2M8.4 6.3 10 8l-1.6 1.7" stroke="{d}" stroke-width="1.5" fill="none" stroke-linecap="round" stroke-linejoin="round"/>',
    'fields': lambda d, m, l: f'<rect x="1.5" y="2" width="13" height="3.4" rx="1" fill="{m}"/><rect x="1.5" y="6.3" width="13" height="3.4" rx="1" fill="{l}"/><rect x="1.5" y="10.6" width="13" height="3.4" rx="1" fill="{m}"/><rect x="3" y="3.1" width="3.5" height="1.2" rx=".6" fill="{d}"/><rect x="3" y="11.7" width="3.5" height="1.2" rx=".6" fill="{d}"/>',
    'person': lambda d, m, l: f'<circle cx="8" cy="5" r="3.3" fill="{m}"/><path d="M1.8 15c0-3.6 2.8-5.8 6.2-5.8s6.2 2.2 6.2 5.8z" fill="{d}"/>',
    'people': lambda d, m, l: f'<circle cx="5.3" cy="5.2" r="2.6" fill="{l}"/><path d="M.8 13.5c0-2.8 2-4.5 4.5-4.5s4.5 1.7 4.5 4.5z" fill="{l}"/><circle cx="10.5" cy="5.7" r="2.9" fill="{m}"/><path d="M5.5 15c0-3.1 2.2-5 5-5s5 1.9 5 5z" fill="{d}"/>',
    'check': lambda d, m, l: f'<circle cx="8" cy="8" r="7" fill="{m}"/><path d="M4.6 8.2 7 10.6l4.5-5" stroke="#fff" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round"/>',
    'doccheck': lambda d, m, l: f'<path d="M3 1.5h6.5l3.5 3.5v9.5H3z" fill="{l}"/><path d="M9.5 1.5V5H13" fill="{m}"/><path d="M5.3 9.5 7.2 11.4l3.6-4" stroke="{d}" stroke-width="1.6" fill="none" stroke-linecap="round" stroke-linejoin="round"/>',
    'link': lambda d, m, l: f'<rect x="1" y="5.2" width="7.5" height="5.6" rx="2.8" fill="none" stroke="{m}" stroke-width="1.8"/><rect x="7.5" y="5.2" width="7.5" height="5.6" rx="2.8" fill="none" stroke="{d}" stroke-width="1.8"/>',
    'envelope': lambda d, m, l: f'<rect x="1" y="3" width="14" height="10" rx="1.5" fill="{m}"/><path d="M1.6 4 8 8.8 14.4 4" stroke="{l}" stroke-width="1.5" fill="none" stroke-linejoin="round"/><circle cx="13" cy="3.5" r="2.5" fill="{d}"/>',
    'gear': lambda d, m, l: f'<circle cx="8" cy="8" r="5.2" fill="{m}"/><g fill="{m}"><rect x="7" y=".6" width="2" height="3" rx=".5"/><rect x="7" y="12.4" width="2" height="3" rx=".5"/><rect x=".6" y="7" width="3" height="2" rx=".5"/><rect x="12.4" y="7" width="3" height="2" rx=".5"/></g><circle cx="8" cy="8" r="2.2" fill="{l}"/>',
    'lock': lambda d, m, l: f'<path d="M4.5 7V5a3.5 3.5 0 0 1 7 0v2" stroke="{d}" stroke-width="1.8" fill="none"/><rect x="2.5" y="7" width="11" height="8" rx="1.5" fill="{m}"/><circle cx="8" cy="10.6" r="1.4" fill="{l}"/>',
    'warning': lambda d, m, l: f'<path d="M8 1.2 15.2 14H.8z" fill="{m}" stroke="{m}" stroke-width="1" stroke-linejoin="round"/><rect x="7.1" y="5.3" width="1.8" height="4.8" rx=".9" fill="#fff"/><circle cx="8" cy="12" r="1" fill="#fff"/>',
    'bell': lambda d, m, l: f'<path d="M8 1.5c-2.8 0-4.5 2-4.5 4.8V10L2 12h12l-1.5-2V6.3C12.5 3.5 10.8 1.5 8 1.5z" fill="{m}"/><circle cx="8" cy="13.6" r="1.7" fill="{d}"/><circle cx="12.5" cy="3.5" r="2" fill="{l}"/>',
    'database': lambda d, m, l: f'<ellipse cx="8" cy="3.5" rx="6" ry="2.3" fill="{l}"/><path d="M2 3.5v9c0 1.3 2.7 2.3 6 2.3s6-1 6-2.3v-9c0 1.3-2.7 2.3-6 2.3S2 4.8 2 3.5z" fill="{m}"/><path d="M2 8c0 1.3 2.7 2.3 6 2.3S14 9.3 14 8" stroke="{d}" stroke-width="1" fill="none"/>',
    'table': lambda d, m, l: f'<rect x="1.5" y="2" width="13" height="12" rx="1.5" fill="{l}"/><rect x="1.5" y="2" width="13" height="3.5" rx="1.5" fill="{m}"/><path d="M1.5 9.5h13M6 5.5V14M10.5 5.5V14" stroke="{d}" stroke-width="1"/>',
    'book': lambda d, m, l: f'<path d="M2 2.5h5c.8 0 1 .4 1 1V15c0-.6-.4-1-1-1H2z" fill="{m}"/><path d="M14 2.5H9c-.8 0-1 .4-1 1V15c0-.6.4-1 1-1h5z" fill="{d}"/><path d="M3.5 5.5h3M3.5 7.7h3M9.5 5.5h3M9.5 7.7h3" stroke="{l}" stroke-width="1"/>',
    'shield': lambda d, m, l: f'<path d="M8 1 14 3.3v4.3c0 3.6-2.6 6.3-6 7.4-3.4-1.1-6-3.8-6-7.4V3.3z" fill="{m}"/><path d="M8 1v14c3.4-1.1 6-3.8 6-7.4V3.3z" fill="{d}"/>',
    'shieldcheck': lambda d, m, l: f'<path d="M8 1 14 3.3v4.3c0 3.6-2.6 6.3-6 7.4-3.4-1.1-6-3.8-6-7.4V3.3z" fill="{m}"/><path d="M5.2 8 7.3 10.1 11 6" stroke="#fff" stroke-width="1.7" fill="none" stroke-linecap="round" stroke-linejoin="round"/>',
    'paragraph': lambda d, m, l: f'<path d="M3 1.5h6.5l3.5 3.5v9.5H3z" fill="{l}"/><path d="M9.5 1.5V5H13" fill="{m}"/><path d="M5 7.5h6M5 9.7h6M5 11.9h4" stroke="{d}" stroke-width="1.1"/>',
    'columns': lambda d, m, l: f'<path d="M8 1 15 4.6H1z" fill="{d}"/><rect x="2.3" y="5.6" width="2" height="6.5" fill="{m}"/><rect x="7" y="5.6" width="2" height="6.5" fill="{m}"/><rect x="11.7" y="5.6" width="2" height="6.5" fill="{m}"/><rect x="1" y="12.6" width="14" height="2.2" rx=".6" fill="{l}"/>',
    'flag': lambda d, m, l: f'<rect x="2" y="1" width="1.6" height="14" rx=".8" fill="{d}"/><path d="M3.6 2h9.8l-2.2 3.4 2.2 3.4H3.6z" fill="{m}"/><path d="M3.6 2h4.9v6.8H3.6z" fill="{l}" opacity=".55"/>',
    'globe': lambda d, m, l: f'<circle cx="8" cy="8" r="7" fill="{m}"/><path d="M1 8h14M8 1c2.3 2 2.3 12 0 14M8 1c-2.3 2-2.3 12 0 14" stroke="{l}" stroke-width="1" fill="none"/>',
    'badge': lambda d, m, l: f'<circle cx="8" cy="6.5" r="5.5" fill="{m}"/><path d="M5 10.5 4 15l4-1.8 4 1.8-1-4.5" fill="{d}"/><path d="m8 3.4 1 2 2.2.3-1.6 1.5.4 2.2L8 8.4l-2 1 .4-2.2-1.6-1.5 2.2-.3z" fill="{l}"/>',
    'gauge': lambda d, m, l: f'<path d="M1.5 11a6.5 6.5 0 0 1 13 0" stroke="{l}" stroke-width="2.4" fill="none" stroke-linecap="round"/><path d="M1.5 11a6.5 6.5 0 0 1 3.4-5.7" stroke="{m}" stroke-width="2.4" fill="none" stroke-linecap="round"/><path d="M8 11 11.2 6.4" stroke="{d}" stroke-width="1.6" stroke-linecap="round"/><circle cx="8" cy="11" r="1.6" fill="{d}"/>',
    'bars': lambda d, m, l: f'<rect x="1.5" y="9" width="3" height="5.5" rx=".6" fill="{l}"/><rect x="6.5" y="5.5" width="3" height="9" rx=".6" fill="{m}"/><rect x="11.5" y="2" width="3" height="12.5" rx=".6" fill="{d}"/>',
    'tag': lambda d, m, l: f'<path d="M1.5 2.5v5l7 7 6-6-7-7h-5c-.6 0-1 .4-1 1z" fill="{m}"/><circle cx="5" cy="5" r="1.4" fill="{l}"/><path d="M8.5 14.5 14.5 8.5" stroke="{d}" stroke-width="1.2"/>',
    'play': lambda d, m, l: f'<rect x="1" y="2" width="14" height="12" rx="2" fill="{l}"/><path d="M6.3 5.2v5.6L11 8z" fill="{d}"/>',
    'script': lambda d, m, l: f'<path d="M3 1.5h7l3 3v10H3z" fill="{l}"/><path d="M10 1.5V4.5h3" fill="{m}"/><path d="M5.3 7h5.4M5.3 9.3h5.4M5.3 11.6h3.4" stroke="{d}" stroke-width="1.2" stroke-linecap="round"/>',
    'idcard': lambda d, m, l: f'<rect x="1" y="3" width="14" height="10" rx="1.5" fill="{l}"/><circle cx="5" cy="7" r="1.8" fill="{d}"/><path d="M2.4 11.4c0-1.6 1.2-2.5 2.6-2.5s2.6.9 2.6 2.5z" fill="{d}"/><rect x="9" y="6" width="4.5" height="1.3" rx=".6" fill="{m}"/><rect x="9" y="8.7" width="3.2" height="1.3" rx=".6" fill="{m}"/>',
    'folder': lambda d, m, l: f'<path d="M1 4c0-.6.4-1 1-1h4l1.5 1.6H14c.6 0 1 .4 1 1V13c0 .6-.4 1-1 1H2c-.6 0-1-.4-1-1z" fill="{m}"/><circle cx="8" cy="8.3" r="1.7" fill="{l}"/><path d="M5 12.6c0-1.7 1.3-2.6 3-2.6s3 .9 3 2.6z" fill="{l}"/>',
    'reset': lambda d, m, l: f'<path d="M13 8a5 5 0 1 1-1.6-3.7" stroke="{m}" stroke-width="2" fill="none" stroke-linecap="round"/><path d="M12.6 1.6v3.6H9" stroke="{d}" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"/>',
}

ICONS = {   # file name: (glyph, hue)
    'pilot': ('gauge', 'pilot'), 'dashboard': ('bars', 'pilot'), 'article30': ('paragraph', 'pilot'),
    'register': ('clipboard', 'register'), 'processing-activity': ('clipboard', 'register'), 'purpose': ('target', 'register'),
    'transfer': ('transfer', 'register'), 'personal-data-field': ('fields', 'register'),
    'persons': ('person', 'persons'), 'data-subject': ('person', 'persons'), 'consent': ('check', 'persons'),
    'consent-text': ('doccheck', 'persons'), 'system-reference': ('link', 'persons'),
    'requests': ('envelope', 'requests'), 'request': ('envelope', 'requests'), 'request-execution': ('gear', 'requests'),
    'holds': ('lock', 'holds'), 'legal-hold': ('lock', 'holds'), 'data-breach': ('warning', 'holds'),
    'breach-notification': ('bell', 'holds'),
    'domains': ('database', 'domains'), 'registered-domain': ('database', 'domains'), 'registered-table': ('table', 'domains'),
    'reference': ('book', 'reference'), 'regulation': ('book', 'reference'), 'regulation-right': ('shield', 'reference'),
    'regulation-article': ('paragraph', 'reference'), 'legal-basis': ('columns', 'reference'),
    'country-regulation': ('flag', 'reference'), 'country': ('globe', 'reference'), 'authority': ('badge', 'reference'),
    'transfer-safeguard': ('shieldcheck', 'reference'), 'data-category': ('tag', 'reference'),
    'subject-category': ('people', 'reference'),
    'kyc': ('shieldcheck', 'kyc'), 'kyc-file': ('folder', 'kyc'), 'identity-document': ('idcard', 'kyc'),
    'screening-alert': ('warning', 'kyc'),
    'demo': ('play', 'demo'), 'demo-scenario': ('script', 'demo'), 'demo-reset': ('reset', 'demo'),
}

LOGO = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 132 36" width="132" height="36">'
        '<path d="M18 4 29 8.2v7.9c0 6.6-4.8 11.6-11 13.6C11.8 27.7 7 22.7 7 16.1V8.2z" fill="#4f46e5"/>'
        '<path d="M18 4v25.7c6.2-2 11-7 11-13.6V8.2z" fill="#3730a3"/>'
        '<rect x="13.2" y="15.5" width="9.6" height="7.5" rx="1.3" fill="#fff"/>'
        '<path d="M15.3 15.5v-2.2a2.7 2.7 0 0 1 5.4 0v2.2" stroke="#fff" stroke-width="1.6" fill="none"/>'
        '<text x="36" y="17" font-family="Helvetica, Arial, sans-serif" font-size="13" font-weight="700" fill="#3730a3">Privacy</text>'
        '<text x="36.5" y="29" font-family="Helvetica, Arial, sans-serif" font-size="8.5" fill="#64748b">ON EBX</text></svg>')


def main(webapp):
    icons = os.path.join(webapp, 'www', 'icons')
    os.makedirs(icons, exist_ok=True)
    for name, (glyph, hue) in ICONS.items():
        body = G[glyph](*HUES[hue])
        open(os.path.join(icons, name + '.svg'), 'w').write(
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" width="16" height="16">{body}</svg>\n')
    open(os.path.join(webapp, 'www', 'logo-privacy.svg'), 'w').write(LOGO + '\n')
    print(f'{len(ICONS)} icons + logo -> {webapp}/www')


if __name__ == '__main__':
    main(sys.argv[1])
