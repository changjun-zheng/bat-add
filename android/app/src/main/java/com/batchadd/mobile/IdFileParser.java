package com.batchadd.mobile;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

public final class IdFileParser {
    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_UNZIPPED_BYTES = 20 * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 600;
    private static final int MAX_TABLE_CELLS = 200000;
    private static final int MAX_ROWS = 50000;
    private static final Pattern ID_PATTERN = Pattern.compile("^\\d{4,15}$");
    private static final Pattern LABELED_ID_PATTERN = Pattern.compile(
            "(?:蝙蝠\\s*id|bat\\s*id|用户\\s*id|账号\\s*id|好友\\s*id|(?<![a-z])id|账号|号码)\\s*[:：]?\\s*(\\d{4,15})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN_SPLIT = Pattern.compile(
            "[\\s,;，；、:：|/\\\\\"'“”‘’()（）\\[\\]【】<>《》{}]+");
    private static final Set<String> BINARY_EXTENSIONS = new LinkedHashSet<>(Arrays.asList(
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic",
            "pdf", "mp3", "wav", "m4a", "amr", "mp4", "mov", "avi", "mkv",
            "apk", "rar", "7z", "exe", "dll", "so"));

    private IdFileParser() {
    }

    public static final class Result {
        public String format = "";
        public final List<String> ids = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
        public int duplicates = 0;
        public int ignoredDigits = 0;
        public boolean headerMatched = false;
    }

    private static final class SheetRef {
        final String name;
        final String path;

        SheetRef(String name, String path) {
            this.name = name;
            this.path = path;
        }
    }

    public static Result parse(byte[] data, String displayName, Set<String> existing) throws IOException {
        if (data == null) {
            throw new IllegalArgumentException("无法读取文件内容");
        }
        if (data.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("文件过大（最大支持 10MB）");
        }
        String name = displayName == null ? "" : displayName.trim().toLowerCase(Locale.ROOT);
        if (name.endsWith(".xls") || name.endsWith(".doc")) {
            throw new IllegalArgumentException(
                    "暂不支持旧版 .xls / .doc，请先在 Office 或 WPS 中另存为 .xlsx / .docx、CSV 或 TXT 后再导入");
        }
        String extension = fileExtension(name);
        if (BINARY_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("仅支持 TXT、CSV、XLSX、DOCX 文件，无法导入该类型文件");
        }

        Result result = new Result();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (existing != null) {
            seen.addAll(existing);
        }

        if (isZip(data)) {
            Map<String, byte[]> zip;
            try {
                zip = readZip(data);
            } catch (Exception exc) {
                throw new IllegalArgumentException("无法读取 Office 文档：" + safeMessage(exc));
            }
            if (zip.containsKey("xl/workbook.xml") || hasEntryPrefix(zip, "xl/worksheets/")) {
                result.format = "Excel 工作簿 (.xlsx)";
                parseXlsx(zip, result, seen);
            } else if (zip.containsKey("word/document.xml")) {
                result.format = "Word 文档 (.docx)";
                parseTextContent(extractDocxText(zip), result, seen);
            } else {
                throw new IllegalArgumentException("文件不是有效的 .xlsx 或 .docx 文档");
            }
        } else {
            if (name.endsWith(".xlsx") || name.endsWith(".docx")) {
                throw new IllegalArgumentException("文件内容与扩展名不匹配，请确认文件未损坏");
            }
            if (!looksLikeText(data)) {
                throw new IllegalArgumentException("文件内容不是文本或受支持的 Office 文档，无法导入");
            }
            String text = decodeText(data);
            if (name.endsWith(".csv")) {
                result.format = "CSV 表格 (.csv)";
                parseTable("CSV", parseCsvRows(text), result, seen);
            } else {
                result.format = "文本文件";
                parseTextContent(text, result, seen);
            }
        }
        return result;
    }

    private static String fileExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot + 1 < name.length() ? name.substring(dot + 1) : "";
    }

    private static boolean looksLikeText(byte[] data) {
        int controlCount = 0;
        for (byte value : data) {
            int b = value & 0xFF;
            if (b == 0) {
                return false;
            }
            if ((b < 0x20 && b != '\t' && b != '\n' && b != '\r') || b == 0x7F) {
                controlCount++;
            }
        }
        return controlCount <= Math.max(2, data.length / 200);
    }

    private static boolean isZip(byte[] data) {
        return data.length >= 4
                && data[0] == 0x50
                && data[1] == 0x4B
                && (data[2] == 0x03 || data[2] == 0x05 || data[2] == 0x07)
                && (data[3] == 0x04 || data[3] == 0x06 || data[3] == 0x08);
    }

    private static Map<String, byte[]> readZip(byte[] data) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0L;
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            byte[] buffer = new byte[8192];
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                if (++count > MAX_ZIP_ENTRIES) {
                    throw new IOException("压缩包内条目过多");
                }
                String entryName = normalizePath(entry.getName().replace('\\', '/'));
                boolean keep = entryName.equals("xl/workbook.xml")
                        || entryName.equals("xl/_rels/workbook.xml.rels")
                        || entryName.equals("xl/sharedStrings.xml")
                        || entryName.startsWith("xl/worksheets/")
                        || entryName.equals("word/document.xml");
                ByteArrayOutputStream output = keep ? new ByteArrayOutputStream() : null;
                int read;
                while ((read = zis.read(buffer)) >= 0) {
                    total += read;
                    if (total > MAX_UNZIPPED_BYTES) {
                        throw new IOException("文档解压后过大（超过 20MB）");
                    }
                    if (output != null) {
                        output.write(buffer, 0, read);
                    }
                }
                if (output != null) {
                    entries.put(entryName, output.toByteArray());
                }
                zis.closeEntry();
            }
        }
        return entries;
    }

    private static boolean hasEntryPrefix(Map<String, byte[]> entries, String prefix) {
        for (String key : entries.keySet()) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizePath(String raw) {
        String path = raw == null ? "" : raw.replace('\\', '/').trim();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        List<String> stack = new ArrayList<>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
            } else {
                stack.add(part);
            }
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) {
                out.append('/');
            }
            out.append(stack.get(i));
        }
        return out.toString();
    }

    private static void parseXlsx(Map<String, byte[]> zip, Result result,
                                  LinkedHashSet<String> seen) throws IOException {
        List<String> sharedStrings = new ArrayList<>();
        byte[] sharedBytes = zip.get("xl/sharedStrings.xml");
        if (sharedBytes != null) {
            try {
                Document doc = parseXml(sharedBytes);
                NodeList items = doc.getElementsByTagNameNS("*", "si");
                for (int i = 0; i < items.getLength(); i++) {
                    Node item = items.item(i);
                    sharedStrings.add(item instanceof Element
                            ? extractTextRuns((Element) item) : "");
                }
            } catch (Exception exc) {
                throw new IOException("无法解析 Excel 共享字符串：" + safeMessage(exc), exc);
            }
        }

        List<SheetRef> sheets = readWorkbookSheets(zip);
        if (sheets.isEmpty()) {
            for (Map.Entry<String, byte[]> entry : zip.entrySet()) {
                if (entry.getKey().matches("xl/worksheets/sheet\\d+\\.xml")) {
                    sheets.add(new SheetRef("Sheet", entry.getKey()));
                }
            }
            Collections.sort(sheets, Comparator.comparingInt(sheet -> sheetNumber(sheet.path)));
        }
        if (sheets.isEmpty()) {
            throw new IOException("Excel 文件中未找到工作表");
        }

        for (SheetRef sheet : sheets) {
            byte[] sheetBytes = zip.get(sheet.path);
            if (sheetBytes == null) {
                continue;
            }
            try {
                List<List<String>> rows = readSheetRows(sheetBytes, sharedStrings);
                parseTable("工作表「" + sheet.name + "」", rows, result, seen);
            } catch (Exception exc) {
                throw new IOException("解析「" + sheet.name + "」失败：" + safeMessage(exc), exc);
            }
        }
    }

    private static int sheetNumber(String path) {
        Matcher matcher = Pattern.compile("(\\d+)\\.xml$").matcher(path);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return Integer.MAX_VALUE;
    }

    private static List<SheetRef> readWorkbookSheets(Map<String, byte[]> zip) {
        List<SheetRef> sheets = new ArrayList<>();
        Map<String, String> rels = new HashMap<>();
        byte[] relsBytes = zip.get("xl/_rels/workbook.xml.rels");
        if (relsBytes != null) {
            try {
                Document relDoc = parseXml(relsBytes);
                NodeList list = relDoc.getElementsByTagNameNS("*", "Relationship");
                for (int i = 0; i < list.getLength(); i++) {
                    if (!(list.item(i) instanceof Element)) {
                        continue;
                    }
                    Element rel = (Element) list.item(i);
                    String id = rel.getAttribute("Id");
                    String target = rel.getAttribute("Target");
                    if (id.isEmpty() || target.isEmpty()) {
                        continue;
                    }
                    String normalized = target.startsWith("/")
                            ? normalizePath(target)
                            : normalizePath(target.startsWith("xl/") ? target : "xl/" + target);
                    rels.put(id, normalized);
                }
            } catch (Exception ignored) {
            }
        }

        byte[] workbookBytes = zip.get("xl/workbook.xml");
        if (workbookBytes != null) {
            try {
                Document doc = parseXml(workbookBytes);
                NodeList list = doc.getElementsByTagNameNS("*", "sheet");
                for (int i = 0; i < list.getLength(); i++) {
                    if (!(list.item(i) instanceof Element)) {
                        continue;
                    }
                    Element sheet = (Element) list.item(i);
                    String name = sheet.getAttribute("name");
                    if (name == null || name.trim().isEmpty()) {
                        name = "Sheet" + (i + 1);
                    }
                    String rid = attrByLocalName(sheet, "id");
                    String path = rels.get(rid);
                    if (path == null || path.isEmpty()) {
                        path = "xl/worksheets/sheet" + (i + 1) + ".xml";
                    }
                    sheets.add(new SheetRef(name, path));
                }
            } catch (Exception ignored) {
            }
        }
        return sheets;
    }

    private static String attrByLocalName(Element element, String localName) {
        NamedNodeMap attrs = element.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node attr = attrs.item(i);
            String name = attr.getLocalName();
            if (localName.equalsIgnoreCase(name != null ? name : attr.getNodeName())) {
                return attr.getNodeValue();
            }
        }
        return "";
    }

    private static List<List<String>> readSheetRows(byte[] xmlBytes, List<String> sharedStrings)
            throws Exception {
        Document doc = parseXml(xmlBytes);
        NodeList rowNodes = doc.getElementsByTagNameNS("*", "row");
        List<List<String>> rows = new ArrayList<>();
        int cellsSeen = 0;
        for (int r = 0; r < rowNodes.getLength(); r++) {
            if (rows.size() >= MAX_ROWS) {
                break;
            }
            if (!(rowNodes.item(r) instanceof Element)) {
                continue;
            }
            Element rowEl = (Element) rowNodes.item(r);
            NodeList cells = rowEl.getElementsByTagNameNS("*", "c");
            TreeMap<Integer, String> values = new TreeMap<>();
            int nextCol = 0;
            for (int c = 0; c < cells.getLength(); c++) {
                if (++cellsSeen > MAX_TABLE_CELLS) {
                    throw new IOException("表格内容过多");
                }
                if (!(cells.item(c) instanceof Element)) {
                    continue;
                }
                Element cell = (Element) cells.item(c);
                String ref = cell.getAttribute("r");
                int col = ref.isEmpty() ? nextCol : columnIndex(ref);
                if (col < 0) {
                    col = nextCol;
                }
                nextCol = col + 1;
                String value = cellValue(cell, sharedStrings);
                if (value != null && !value.trim().isEmpty()) {
                    values.put(col, value);
                }
            }
            if (values.isEmpty()) {
                rows.add(new ArrayList<>());
            } else {
                int maxCol = values.lastKey();
                List<String> row = new ArrayList<>(Collections.nCopies(maxCol + 1, ""));
                for (Map.Entry<Integer, String> entry : values.entrySet()) {
                    if (entry.getKey() < row.size()) {
                        row.set(entry.getKey(), entry.getValue());
                    }
                }
                rows.add(row);
            }
        }
        return rows;
    }

    private static int columnIndex(String ref) {
        int value = 0;
        boolean sawLetter = false;
        for (int i = 0; i < ref.length(); i++) {
            char ch = Character.toUpperCase(ref.charAt(i));
            if (ch >= 'A' && ch <= 'Z') {
                sawLetter = true;
                value = value * 26 + (ch - 'A' + 1);
            } else if (Character.isDigit(ch)) {
                break;
            }
        }
        return sawLetter ? value - 1 : -1;
    }

    private static String cellValue(Element cell, List<String> sharedStrings) {
        String type = cell.getAttribute("t");
        if ("inlineStr".equals(type)) {
            return extractTextRuns(cell);
        }
        String raw = firstDescendantText(cell, "v");
        if ("s".equals(type)) {
            try {
                int index = Integer.parseInt(raw.trim());
                return index >= 0 && index < sharedStrings.size() ? sharedStrings.get(index) : "";
            } catch (NumberFormatException exc) {
                return "";
            }
        }
        if ("b".equals(type)) {
            return "1".equals(raw.trim()) ? "TRUE" : "FALSE";
        }
        if ("e".equals(type)) {
            return "";
        }
        String value = raw.trim();
        if (type == null || type.isEmpty() || "n".equals(type)) {
            if (value.matches("^\\d+\\.0+$")) {
                return value.replaceFirst("\\.0+$", "");
            }
            if (value.matches("^\\d+(\\.\\d+)?[Ee][+-]?\\d+$")) {
                try {
                    double number = Double.parseDouble(value);
                    if (number == Math.rint(number) && Math.abs(number) < 1e15) {
                        return String.format(Locale.ROOT, "%.0f", number);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return value;
    }

    private static String firstDescendantText(Element element, String localName) {
        NodeList list = element.getElementsByTagNameNS("*", localName);
        if (list.getLength() == 0) {
            return "";
        }
        String text = list.item(0).getTextContent();
        return text == null ? "" : text;
    }

    private static String extractTextRuns(Element element) {
        StringBuilder out = new StringBuilder();
        NodeList texts = element.getElementsByTagNameNS("*", "t");
        for (int i = 0; i < texts.getLength(); i++) {
            String part = texts.item(i).getTextContent();
            if (part != null) {
                out.append(part);
            }
        }
        return out.toString();
    }

    private static String extractDocxText(Map<String, byte[]> zip) throws IOException {
        byte[] docBytes = zip.get("word/document.xml");
        if (docBytes == null) {
            throw new IOException("Word 文档缺少正文内容");
        }
        try {
            Document doc = parseXml(docBytes);
            NodeList paragraphs = doc.getElementsByTagNameNS("*", "p");
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < paragraphs.getLength(); i++) {
                if (!(paragraphs.item(i) instanceof Element)) {
                    continue;
                }
                StringBuilder paragraph = new StringBuilder();
                collectDocxRuns(paragraphs.item(i), paragraph);
                String line = paragraph.toString().trim();
                if (!line.isEmpty()) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(line);
                }
            }
            return out.toString();
        } catch (Exception exc) {
            throw new IOException("无法解析 Word 文档：" + safeMessage(exc), exc);
        }
    }

    private static void collectDocxRuns(Node node, StringBuilder out) {
        if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
            out.append(node.getNodeValue());
            return;
        }
        if (node instanceof Element) {
            String local = node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
            if ("tab".equals(local)) {
                out.append('\t');
                return;
            }
            if ("br".equals(local) || "cr".equals(local)) {
                out.append('\n');
                return;
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectDocxRuns(children.item(i), out);
        }
    }

    private static void parseTable(String label, List<List<String>> rows, Result result,
                                   LinkedHashSet<String> seen) {
        int headerRow = -1;
        List<Integer> headerCols = new ArrayList<>();
        Map<Integer, String> headerNames = new LinkedHashMap<>();
        int headerScanRows = Math.min(rows.size(), 6);
        for (int r = 0; r < headerScanRows; r++) {
            List<String> row = rows.get(r);
            List<Integer> matched = new ArrayList<>();
            Map<Integer, String> names = new LinkedHashMap<>();
            for (int c = 0; c < row.size(); c++) {
                String cell = cleanCell(row.get(c));
                if (isIdHeader(cell)) {
                    matched.add(c);
                    names.put(c, cell);
                }
            }
            if (!matched.isEmpty()) {
                headerRow = r;
                headerCols = matched;
                headerNames = names;
                break;
            }
        }

        if (headerRow >= 0) {
            result.headerMatched = true;
            StringBuilder names = new StringBuilder();
            for (String name : headerNames.values()) {
                if (names.length() > 0) {
                    names.append("、");
                }
                names.append(name);
            }
            result.notes.add(label + "：按表头列「" + names + "」识别");
            for (int r = headerRow + 1; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                for (int col : headerCols) {
                    if (col < row.size()) {
                        addIdFromStructuredCell(row.get(col), result, seen);
                    }
                }
            }
        } else {
            result.notes.add(label + "：未检测到 ID 表头，已提取表格中的独立数字，请核对");
            for (List<String> row : rows) {
                for (String cell : row) {
                    addIdFromStructuredCell(cell, result, seen);
                }
            }
        }
    }

    private static void addIdFromStructuredCell(String raw, Result result, LinkedHashSet<String> seen) {
        String cell = cleanCell(raw);
        if (cell.isEmpty()) {
            return;
        }
        if (ID_PATTERN.matcher(cell).matches()) {
            addId(cell, result, seen);
            return;
        }
        Matcher matcher = LABELED_ID_PATTERN.matcher(cell);
        while (matcher.find()) {
            addId(matcher.group(1), result, seen);
        }
    }

    private static void parseTextContent(String text, Result result, LinkedHashSet<String> seen) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        int labeledFound = 0;
        Matcher matcher = LABELED_ID_PATTERN.matcher(text);
        while (matcher.find()) {
            labeledFound++;
            addId(matcher.group(1), result, seen);
        }
        if (labeledFound > 0) {
            result.notes.add("检测到显式 ID 标签，仅采用标签后的号码，忽略其他数字");
            return;
        }

        result.notes.add("未检测到显式 ID 标签，已提取单独出现的 4–15 位数字，请核对");
        for (String token : TOKEN_SPLIT.split(text)) {
            String value = trimPunctuation(token);
            if (value.isEmpty()) {
                continue;
            }
            if (ID_PATTERN.matcher(value).matches()) {
                addId(value, result, seen);
            } else if (containsDigit(value)) {
                result.ignoredDigits++;
            }
        }
    }

    private static void addId(String value, Result result, LinkedHashSet<String> seen) {
        if (value == null || !ID_PATTERN.matcher(value).matches()) {
            return;
        }
        if (seen.add(value)) {
            result.ids.add(value);
        } else {
            result.duplicates++;
        }
    }

    private static boolean isIdHeader(String raw) {
        if (raw == null) {
            return false;
        }
        String compact = raw.replaceAll("[\\s:：\\-_/]+", "").toLowerCase(Locale.ROOT);
        if (compact.isEmpty()) {
            return false;
        }
        if ("id".equals(compact)
                || "batid".equals(compact)
                || "蝙蝠id".equals(compact)
                || "用户id".equals(compact)
                || "账号id".equals(compact)
                || "好友id".equals(compact)
                || "账号".equals(compact)
                || "号码".equals(compact)
                || "蝙蝠号".equals(compact)
                || "蝙蝠号码".equals(compact)
                || "用户号".equals(compact)
                || "用户号码".equals(compact)
                || "好友号码".equals(compact)) {
            return true;
        }
        return compact.endsWith("id")
                && (compact.contains("蝙蝠")
                || compact.contains("bat")
                || compact.contains("用户")
                || compact.contains("好友")
                || compact.contains("账号"));
    }

    private static List<List<String>> parseCsvRows(String text) {
        char delimiter = detectDelimiter(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
                continue;
            }
            if (ch == '"' && field.length() == 0) {
                inQuotes = true;
            } else if (ch == delimiter) {
                row.add(field.toString());
                field.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                if (rows.size() > MAX_ROWS) {
                    break;
                }
            } else {
                field.append(ch);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private static char detectDelimiter(String text) {
        int commas = 0;
        int semicolons = 0;
        int tabs = 0;
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (ch == ',') {
                    commas++;
                } else if (ch == ';') {
                    semicolons++;
                } else if (ch == '\t') {
                    tabs++;
                } else if (ch == '\n' || ch == '\r') {
                    break;
                }
            }
        }
        if (semicolons > commas && semicolons >= tabs) {
            return ';';
        }
        if (tabs > commas && tabs > semicolons) {
            return '\t';
        }
        return ',';
    }

    private static String cleanCell(String raw) {
        if (raw == null) {
            return "";
        }
        return trimPunctuation(raw.replace('\u00A0', ' ').replace("\uFEFF", "").trim());
    }

    private static String trimPunctuation(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && !Character.isLetterOrDigit(value.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    private static boolean containsDigit(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isDigit(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String decodeText(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return stripBom(text);
        } catch (CharacterCodingException exc) {
            return stripBom(new String(bytes, Charset.forName("GB18030")));
        }
    }

    private static String stripBom(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static Document parseXml(byte[] xmlBytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        setFeatureQuietly(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
        setFeatureQuietly(factory, "http://xml.org/sax/features/external-general-entities", false);
        setFeatureQuietly(factory, "http://xml.org/sax/features/external-parameter-entities", false);
        setFeatureQuietly(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        try {
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
        } catch (Exception ignored) {
        }
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) ->
                new InputSource(new ByteArrayInputStream(new byte[0])));
        return builder.parse(new ByteArrayInputStream(xmlBytes));
    }

    private static void setFeatureQuietly(DocumentBuilderFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (Exception ignored) {
        }
    }

    private static String safeMessage(Exception exc) {
        String message = exc.getMessage();
        return message == null || message.trim().isEmpty()
                ? exc.getClass().getSimpleName() : message;
    }
}
