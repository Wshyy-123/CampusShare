import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { parseImportFile } from "../src/utils/importFile.ts";

// Run the actual browser parser against equivalent CSV and binary XLSX fixtures.
for (const type of ["date", "weekly"]) {
  const results = [];
  for (const extension of ["csv", "xlsx"]) {
    const name = `schedule-import-${type}-template.${extension}`;
    const bytes = await readFile(new URL(`../../docs/testing/${name}`, import.meta.url));
    const rows = await parseImportFile(new File([bytes], name));
    assert.equal(rows.length, 4);
    assert.equal(rows[0].cells[0], "资源编号");
    assert.equal(rows[1].cells[0], "501");
    results.push(rows);
  }
  assert.deepEqual(results[0], results[1]);
}
const quoted = await parseImportFile(new File(['\uFEFFa,b\r\n"课程,说明","含""引号"\r\n'], "quoted.csv"));
assert.deepEqual(quoted, [
  { number: 1, cells: ["a", "b"] },
  { number: 2, cells: ["课程,说明", '含"引号'] },
]);
await assert.rejects(() => parseImportFile(new File([""], "unsupported.pdf")), /仅支持/);
const protectedCsv = await parseImportFile(new File([
  '资源编号,日期,开始时间,结束时间,课程说明\r\n201,2026-12-11,10:00,11:00,"\t=1+1"\r\n',
], "protected.csv"));
assert.equal(protectedCsv[1].cells[4], "\t=1+1");
assert.equal(protectedCsv[1].cells[4].trim(), "=1+1");
console.log("CSV/XLSX date and weekly templates, quoted fields and unsupported format checks passed");
