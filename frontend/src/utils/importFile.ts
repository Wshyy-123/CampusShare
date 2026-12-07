/**
 * 课表导入文件解析：CSV 手写解析，XLSX 经 SheetJS 在浏览器读取。
 * 保留 CSV 记录起始行或 Excel 工作表行号，便于定位导入结果。
 */

export interface ImportFileRow {
  number: number;
  cells: string[];
}

export async function parseImportFile(file: File): Promise<ImportFileRow[]> {
  const name = file.name.toLowerCase();
  if (name.endsWith(".csv")) {
    const text = await file.text();
    return parseCsv(text);
  }
  if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
    return parseXlsx(file);
  }
  throw new Error("仅支持 .xlsx 或 .csv 课表文件");
}

function parseCsv(text: string): ImportFileRow[] {
  const rows: ImportFileRow[] = [];
  let row: string[] = [];
  let field = "";
  let inQuotes = false;
  let line = 1;
  let rowStart = line;
  const source = text.replace(/^\uFEFF/, "");
  for (let i = 0; i < source.length; i += 1) {
    const char = source[i];
    if (inQuotes) {
      if (char === '"') {
        if (source[i + 1] === '"') {
          field += '"';
          i += 1;
        } else {
          inQuotes = false;
        }
      } else {
        if (char === "\n" || (char === "\r" && source[i + 1] !== "\n")) line++;
        field += char;
      }
    } else if (char === '"') {
      inQuotes = true;
    } else if (char === ",") {
      row.push(field);
      field = "";
    } else if (char === "\n" || char === "\r") {
      if (char === "\r" && source[i + 1] === "\n") i += 1;
      row.push(field);
      field = "";
      rows.push({ number: rowStart, cells: row });
      rowStart = ++line;
      row = [];
    } else {
      field += char;
    }
  }
  if (inQuotes) throw new Error(`第 ${rowStart} 行的 CSV 引号未闭合。`);
  row.push(field);
  if (row.some((cell) => cell.trim() !== "")) rows.push({ number: rowStart, cells: row });
  return rows;
}

async function parseXlsx(file: File): Promise<ImportFileRow[]> {
  const XLSX = await import("xlsx");
  const buffer = await file.arrayBuffer();
  const workbook = XLSX.read(buffer, { type: "array" });
  const sheetName = workbook.SheetNames[0];
  if (!sheetName) return [];
  const sheet = workbook.Sheets[sheetName];
  const range = sheet["!ref"];
  if (!range) return [];
  const firstRow = XLSX.utils.decode_range(range).s.r + 1;
  return XLSX.utils.sheet_to_json<string[]>(sheet, {
    header: 1,
    raw: false,
    blankrows: true,
    defval: "",
  }).map((cells, index) => ({ number: firstRow + index, cells }));
}
