// Labels of the enumeration values of PrivacyGovernance, written through the DMA screen (6.3.0-rc4 exposes these facets
// neither to Data Services nor to the data-model MCP server). Same words as Localized.code in the module.
//
// Use, in a browser signed in to EBX as an administrator:
//   1. once: localStorage.setItem('__codes', <the JSON printed by: python3 tools/model/enum_codes.py>)
//   2. for each enumeration field (python3 tools/model/enum_codes.py --paths): open
//      /ebx-ui/ui/advanced/dma/PrivacyGovernance?nodePath=<path>, wait for the form, run fill('<field name>') in the
//      page, click the form's Save button;
//   3. publish the model (data-model publish_data_model), then check with tools/model/enum_codes.py --check.
// The default label and the English label take the English text, the French label the French one.
function fill(field) {
  const C = JSON.parse(localStorage.getItem('__codes'));
  const f = [...document.querySelectorAll('iframe')].map(x => { try { return x.contentDocument } catch (e) { return null } })
    .find(d => d && d.querySelector('input[name*="xsEnumeration_5f_0_5f__5f_value"]'));
  if (!f) return 'NOFORM';
  const out = [];
  const set = (e, v) => { e.value = v; e.dispatchEvent(new Event('input', { bubbles: true })); e.dispatchEvent(new Event('change', { bubbles: true })); };
  for (let i = 0; ; i++) {
    const v = f.querySelector('input[name*="xsEnumeration_5f_' + i + '_5f__5f_value"]');
    if (!v) break;
    if (!v.value) continue;   // empty template rows of the form
    const l = C[field + '.' + v.value] || C[v.value];
    if (!l) { out.push(v.value + ':MISSING'); continue; }
    const p = '___40_cfvAO__constraintsSimple__xsEnumeration_5b_' + i + '_5d___';
    const d = f.querySelector('[name="' + p + 'osdLabel"]'), en = f.querySelector('[name="' + p + 'localizedLabel_label_en_US"]'),
      fr = f.querySelector('[name="' + p + 'localizedLabel_label_fr_FR"]');
    if (!en || !fr) { out.push(v.value + ':NOINPUT'); continue; }
    if (d) set(d, l[1]);
    set(en, l[1]);
    set(fr, l[0]);
    out.push(v.value);
  }
  return field + ': ' + out.join(',');
}
