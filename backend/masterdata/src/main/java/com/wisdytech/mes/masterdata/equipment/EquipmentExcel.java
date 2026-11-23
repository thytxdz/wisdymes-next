package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.EquipmentView;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.ImportResult;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.StationRef;
import com.wisdytech.mes.masterdata.equipment.EquipmentService.ImportOutcome;
import com.wisdytech.mes.masterdata.equipment.EquipmentService.ImportRow;
import com.wisdytech.mes.masterdata.equipment.EquipmentService.RowError;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.FileDecryptor;
import com.wisdytech.mes.platform.excel.Excel;
import com.wisdytech.mes.platform.excel.ExcelColumn;
import com.wisdytech.mes.platform.excel.ExcelRow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 设备台账的 Excel 导入导出（2026-11-22 决策）。
 * <p>
 * 导出的文件和导入模板的列完全一样，导出、修改、再导入可以来回用。导入按设备编码匹配：已有的更新，没有的新增。
 * <ul>
 *   <li>只有编码、名称必填，其他列都可以空着；<b>空着的单元格对已有设备不做修改</b>，所以可以先导入编码和名称，
 *   以后再补其他信息（导入或在页面上批量修改），不会把已经维护好的内容清空；</li>
 *   <li>型号、车间、环境区、部门填编码，责任人填账号，工位填工位编码（多个用逗号分隔，填了就整体替换原来挂的工位）；</li>
 *   <li>资产状态只对新设备有效；已有设备的资产状态要在页面上改（会记变化记录）；</li>
 *   <li>最后三列（设备类别、厂家跟着型号，状态）只在导出时有意义，导入时忽略；</li>
 *   <li>先检查全部行，有任何错误就整批不导入，并告诉用户每一行错在哪里。</li>
 * </ul>
 */
@Component
class EquipmentExcel {

    /** Excel 的列，顺序就是文件里的列顺序。 */
    static final List<String> FIELDS = List.of("code", "name", "model", "grade", "assetStatus", "assetNo",
            "serialNo", "manufactureDate", "arrivalDate", "acceptanceDate", "stations", "workshop", "envZone",
            "responsible", "department", "remark", "category", "supplier", "status");

    private static final Pattern CODE = Pattern.compile(EquipmentDtos.CODE_PATTERN);
    private static final Pattern DATE = Pattern.compile("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$");
    /** 工位编码之间可以用中英文逗号、分号、空格或换行分隔 */
    private static final Pattern LIST_SEPARATOR = Pattern.compile("[,，;；\\s]+");

    private final EquipmentService service;
    private final FileDecryptor decryptor;
    private final MessageSource messages;
    private final Dictionaries dictionaries;
    private final int maxImportRows;

    EquipmentExcel(EquipmentService service, FileDecryptor decryptor, MessageSource messages,
                   Dictionaries dictionaries, @Value("${wisdymes.excel.max-import-rows:5000}") int maxImportRows) {
        this.service = service;
        this.decryptor = decryptor;
        this.messages = messages;
        this.dictionaries = dictionaries;
        this.maxImportRows = maxImportRows;
    }

    void export(List<EquipmentView> rows, OutputStream out) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        Map<Long, String> places = rows.isEmpty() ? Map.of() : service.placeCodes();
        Map<Long, String> users = rows.isEmpty() ? Map.of() : service.usernames();
        List<Function<EquipmentView, ?>> values = List.of(
                EquipmentView::code, EquipmentView::name, EquipmentView::modelCode,
                x -> label(EquipmentPermissions.GRADE, x.grade()),
                x -> label(EquipmentPermissions.ASSET_STATUS, x.assetStatus().name()),
                EquipmentView::assetNo, EquipmentView::serialNo,
                EquipmentView::manufactureDate, EquipmentView::arrivalDate, EquipmentView::acceptanceDate,
                x -> String.join(",", x.stations().stream().map(StationRef::code).toList()),
                x -> places.get(x.workshopId()), x -> places.get(x.envZoneId()),
                x -> users.get(x.responsibleUserId()), x -> places.get(x.departmentId()),
                EquipmentView::remark,
                x -> x.category() == null ? null : label(EquipmentPermissions.CATEGORY, x.category().name()),
                EquipmentView::supplierName,
                x -> text("platform.status." + x.status().name(), locale));
        List<ExcelColumn<EquipmentView>> columns = new ArrayList<>();
        for (int i = 0; i < FIELDS.size(); i++) {
            columns.add(new ExcelColumn<>(column(FIELDS.get(i), locale), values.get(i)));
        }
        Excel.write(out, text("masterdata.equipment.sheet", locale), columns, rows);
    }

    ImportResult importFile(String filename, InputStream content, boolean activate) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<ExcelRow> rows = Excel.read(decryptor.decrypt(filename, content), FIELDS.size(), maxImportRows);
        // 按行号排好的错误：格式错误和业务规则错误一次都告诉用户
        TreeMap<Integer, List<String>> errors = new TreeMap<>();
        List<ImportRow> parsed = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        for (ExcelRow row : rows) {
            List<String> rowErrors = errors.computeIfAbsent(row.rowNumber(), k -> new ArrayList<>());
            String code = row.cell(0);
            int before = rowErrors.size();
            if (code.isEmpty()) {
                rowErrors.add(column("code", locale) + ": " + text("masterdata.equipment.import.required", locale));
            } else if (code.length() > 64 || !CODE.matcher(code).matches()) {
                rowErrors.add(column("code", locale) + ": " + text("masterdata.equipment.codeInvalid", locale));
            } else if (!seenCodes.add(code)) {
                rowErrors.add(text("masterdata.equipment.import.duplicateInFile", locale, code));
            }
            boolean codeOk = rowErrors.size() == before;
            if (row.cell(1).isEmpty()) {
                rowErrors.add(column("name", locale) + ": " + text("masterdata.equipment.import.required", locale));
            }
            String name = limited(row, 1, "name", 200, rowErrors, locale);
            String grade = dictValue(row, 3, "grade", EquipmentPermissions.GRADE, rowErrors, locale);
            String asset = dictValue(row, 4, "assetStatus", EquipmentPermissions.ASSET_STATUS, rowErrors, locale);
            String assetNo = limited(row, 5, "assetNo", 64, rowErrors, locale);
            String serialNo = limited(row, 6, "serialNo", 64, rowErrors, locale);
            LocalDate manufactured = date(row, 7, "manufactureDate", rowErrors, locale);
            LocalDate arrived = date(row, 8, "arrivalDate", rowErrors, locale);
            LocalDate accepted = date(row, 9, "acceptanceDate", rowErrors, locale);
            List<String> stations = row.cell(10).isEmpty() ? null
                    : Arrays.stream(LIST_SEPARATOR.split(row.cell(10))).filter(s -> !s.isEmpty()).distinct().toList();
            String remark = limited(row, 15, "remark", 500, rowErrors, locale);
            // 编码有错的行不再做业务检查（例如编码重复时，不知道该按哪一行算）；其他列的格式错误不影响检查
            if (codeOk) {
                parsed.add(new ImportRow(row.rowNumber(), code, name, blank(row.cell(2)), grade,
                        asset == null ? null : AssetStatus.valueOf(asset), assetNo, serialNo, manufactured, arrived,
                        accepted, stations, blank(row.cell(11)), blank(row.cell(12)), blank(row.cell(13)),
                        blank(row.cell(14)), remark));
            }
        }
        if (rows.isEmpty()) {
            return new ImportResult(0, 0, List.of(text("masterdata.equipment.import.empty", locale)));
        }
        boolean formatOk = errors.values().stream().allMatch(List::isEmpty);
        ImportOutcome outcome = service.importRows(parsed, activate, formatOk);
        for (RowError e : outcome.errors()) {
            String message = text(e.code(), locale, e.args());
            errors.get(e.rowNumber()).add(e.field() == null ? message : column(e.field(), locale) + ": " + message);
        }
        List<String> messages = new ArrayList<>();
        errors.forEach((rowNumber, list) -> list.forEach(
                m -> messages.add(text("platform.import.rowError", locale, rowNumber, m))));
        if (!messages.isEmpty()) {
            return new ImportResult(0, 0, messages);
        }
        return new ImportResult(outcome.created(), outcome.updated(), List.of());
    }

    // ---------- 内部 ----------

    private String limited(ExcelRow row, int index, String field, int max, List<String> errors, Locale locale) {
        String cell = row.cell(index);
        if (cell.length() > max) {
            errors.add(column(field, locale) + ": " + text("masterdata.equipment.import.tooLong", locale, max));
        }
        return blank(cell);
    }

    /** 字典字段：填编码或当前语言的显示名称都可以。 */
    private String dictValue(ExcelRow row, int index, String field, String dict, List<String> errors, Locale locale) {
        String cell = row.cell(index);
        if (cell.isEmpty()) {
            return null;
        }
        String value = dictionaries.options(dict).stream()
                .filter(o -> o.value().equalsIgnoreCase(cell) || o.label().equals(cell))
                .map(Dictionaries.Option::value).findFirst().orElse(null);
        if (value == null) {
            errors.add(column(field, locale) + ": " + text("masterdata.equipment.import.badValue", locale, cell));
        }
        return value;
    }

    /** 日期：Excel 的日期单元格，或者文字 2026-11-22、2026/11/22、2026.11.22 */
    private LocalDate date(ExcelRow row, int index, String field, List<String> errors, Locale locale) {
        String cell = row.cell(index);
        if (cell.isEmpty()) {
            return null;
        }
        Matcher m = DATE.matcher(cell);
        if (m.matches()) {
            try {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                        Integer.parseInt(m.group(3)));
            } catch (DateTimeException ignored) {
                // 下面统一报错
            }
        }
        errors.add(column(field, locale) + ": " + text("masterdata.equipment.import.badDate", locale, cell));
        return null;
    }

    private String label(String dict, String value) {
        return value == null ? null : dictionaries.label(dict, value);
    }

    private static String blank(String cell) {
        return cell.isEmpty() ? null : cell;
    }

    private String column(String field, Locale locale) {
        return text("masterdata.equipment.column." + field, locale);
    }

    private String text(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }
}
