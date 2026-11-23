package com.wisdytech.mes.masterdata.operation;

import com.wisdytech.mes.masterdata.operation.OperationDtos.ImportResult;
import com.wisdytech.mes.masterdata.operation.OperationDtos.OperationView;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ParamInput;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ParamView;
import com.wisdytech.mes.masterdata.operation.OperationService.ImportedOperation;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.FileDecryptor;
import com.wisdytech.mes.platform.excel.Excel;
import com.wisdytech.mes.platform.excel.ExcelColumn;
import com.wisdytech.mes.platform.excel.ExcelRow;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 工序和工序参数的 Excel 导入导出，两个文件：
 * <ul>
 *   <li>工序：一行一道工序，工段填编码，极性等字典字段填编码或显示名称都可以，是否类字段填"是/否"；
 *   最后一列"状态"只在导出时有意义；</li>
 *   <li>参数：一行一个参数，第一列是工序编码（工序要先存在）。</li>
 * </ul>
 * 名称按用户当前语言读写，其他语言的名称保留不动。先校验全部行，有任何错误就整批不导入，并告诉用户每一行错在哪里。
 */
@Component
class OperationExcel {

    static final List<String> FIELDS = List.of("code", "name", "area", "polarity", "reportPoint", "codingPoint",
            "sortOrder", "remark", "status");
    static final List<String> PARAM_FIELDS = List.of("operation", "paramType", "code", "name", "dataType", "unit",
            "decimals", "required", "judge", "spc", "source", "collectMode", "settingCode", "special", "remark");

    private final OperationService service;
    private final FileDecryptor decryptor;
    private final Validator validator;
    private final MessageSource messages;
    private final Dictionaries dictionaries;
    private final int maxImportRows;

    OperationExcel(OperationService service, FileDecryptor decryptor, Validator validator, MessageSource messages,
                   Dictionaries dictionaries, @Value("${wisdymes.excel.max-import-rows:5000}") int maxImportRows) {
        this.service = service;
        this.decryptor = decryptor;
        this.validator = validator;
        this.messages = messages;
        this.dictionaries = dictionaries;
        this.maxImportRows = maxImportRows;
    }

    void export(List<OperationView> operations, OutputStream out) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<Function<OperationView, ?>> values = List.of(
                OperationView::code, o -> name(o.names(), locale), OperationView::areaCode,
                o -> label(OperationPermissions.POLARITY, o.polarity()), o -> yesNo(o.reportPoint(), locale),
                o -> yesNo(o.codingPoint(), locale), OperationView::sortOrder, OperationView::remark,
                o -> text("platform.status." + o.status().name(), locale));
        List<ExcelColumn<OperationView>> columns = new ArrayList<>();
        for (int i = 0; i < FIELDS.size(); i++) {
            columns.add(new ExcelColumn<>(fieldLabel(FIELDS.get(i), locale), values.get(i)));
        }
        Excel.write(out, text("masterdata.operation.sheet", locale), columns, operations);
    }

    void exportParams(List<OperationView> operations, OutputStream out) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        record Row(String operation, ParamView p) {
        }
        List<Row> rows = new ArrayList<>();
        // 导出按参数类型分组（和页面上的页签顺序一样）
        operations.forEach(o -> o.params().stream()
                .sorted(Comparator.comparing((ParamView p) -> p.paramType().ordinal()).thenComparingInt(ParamView::sortOrder))
                .forEach(p -> rows.add(new Row(o.code(), p))));
        List<Function<Row, ?>> values = List.of(
                Row::operation, r -> label(OperationPermissions.PARAM_TYPE, r.p().paramType()), r -> r.p().code(),
                r -> name(r.p().names(), locale), r -> label(OperationPermissions.DATA_TYPE, r.p().dataType()),
                r -> r.p().unit() == null ? null : dictionaries.label(OperationPermissions.UNIT, r.p().unit()),
                r -> r.p().decimals(), r -> r.p().paramType() == ParamType.SETTING ? null : yesNo(r.p().required(), locale),
                r -> r.p().paramType() == ParamType.PRODUCT ? yesNo(r.p().judge(), locale) : null,
                r -> r.p().paramType() == ParamType.PRODUCT ? yesNo(r.p().spc(), locale) : null,
                r -> label(OperationPermissions.SOURCE, r.p().source()),
                r -> label(OperationPermissions.COLLECT_MODE, r.p().collectMode()),
                r -> r.p().settingCode(),
                r -> r.p().paramType() == ParamType.SETTING ? null : yesNo(r.p().special(), locale),
                r -> r.p().remark());
        List<ExcelColumn<Row>> columns = new ArrayList<>();
        for (int i = 0; i < PARAM_FIELDS.size(); i++) {
            columns.add(new ExcelColumn<>(paramLabel(PARAM_FIELDS.get(i), locale), values.get(i)));
        }
        Excel.write(out, text("masterdata.operation.paramSheet", locale), columns, rows);
    }

    ImportResult importFile(String filename, InputStream content, boolean activate) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<ExcelRow> rows = Excel.read(decryptor.decrypt(filename, content), FIELDS.size(), maxImportRows);
        Map<String, Long> areas = service.areaIdsByCode();
        List<String> errors = new ArrayList<>();
        List<ImportedOperation> operations = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ExcelRow row : rows) {
            List<String> rowErrors = new ArrayList<>();
            String code = row.cell(0);
            if (code.isEmpty()) {
                rowErrors.add(fieldLabel("code", locale) + ": " + text("masterdata.operation.import.required", locale));
            } else if (!code.matches(OperationDtos.CODE_PATTERN) || code.length() > 64) {
                rowErrors.add(fieldLabel("code", locale) + ": " + text("masterdata.operation.codeInvalid", locale));
            } else if (!seen.add(code)) {
                rowErrors.add(text("masterdata.operation.import.duplicateInFile", locale, code));
            }
            if (row.cell(1).length() > 100) {
                rowErrors.add(fieldLabel("name", locale) + ": " + text("masterdata.operation.import.tooLong", locale, 100));
            }
            if (activate && row.cell(1).isEmpty()) {
                rowErrors.add(fieldLabel("name", locale) + ": " + text("platform.data.requiredToActivate", locale));
            }
            Long areaId = null;
            if (!row.cell(2).isEmpty()) {
                areaId = areas.get(row.cell(2));
                if (areaId == null) {
                    rowErrors.add(fieldLabel("area", locale) + ": "
                            + text("masterdata.operation.import.badArea", locale, row.cell(2)));
                }
            }
            Polarity polarity = parse(row.cell(3), OperationPermissions.POLARITY, Polarity.class, "polarity",
                    rowErrors, locale, FIELDS);
            Boolean report = parseBoolean(row.cell(4), "reportPoint", rowErrors, locale, FIELDS);
            Boolean coding = parseBoolean(row.cell(5), "codingPoint", rowErrors, locale, FIELDS);
            Integer sortOrder = parseInt(row.cell(6), "sortOrder", 0, 99999, rowErrors, locale, FIELDS);
            if (row.cell(7).length() > 500) {
                rowErrors.add(fieldLabel("remark", locale) + ": " + text("masterdata.operation.import.tooLong", locale, 500));
            }
            rowErrors.forEach(e -> errors.add(text("platform.import.rowError", locale, row.rowNumber(), e)));
            operations.add(new ImportedOperation(code, row.cell(1), areaId, polarity, Boolean.TRUE.equals(report),
                    Boolean.TRUE.equals(coding), sortOrder, row.cell(7).isEmpty() ? null : row.cell(7)));
        }
        if (rows.isEmpty()) {
            errors.add(text("masterdata.operation.import.empty", locale));
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        return service.upsert(operations, activate, locale.toLanguageTag());
    }

    ImportResult importParams(String filename, InputStream content) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<ExcelRow> rows = Excel.read(decryptor.decrypt(filename, content), PARAM_FIELDS.size(), maxImportRows);
        List<String> errors = new ArrayList<>();
        Map<String, List<ParamInput>> byOperation = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        Set<String> operations = service.codes();
        for (ExcelRow row : rows) {
            List<String> rowErrors = new ArrayList<>();
            String operation = row.cell(0);
            if (operation.isEmpty()) {
                rowErrors.add(paramLabel("operation", locale) + ": " + text("masterdata.operation.import.required", locale));
            } else if (!operations.contains(operation)) {
                rowErrors.add(paramLabel("operation", locale) + ": "
                        + text("masterdata.operation.import.badOperation", locale, operation));
            }
            ParamType type = parse(row.cell(1), OperationPermissions.PARAM_TYPE, ParamType.class, "paramType",
                    rowErrors, locale, PARAM_FIELDS);
            ParamDataType dataType = parse(row.cell(4), OperationPermissions.DATA_TYPE, ParamDataType.class,
                    "dataType", rowErrors, locale, PARAM_FIELDS);
            if (row.cell(1).isEmpty()) {
                rowErrors.add(paramLabel("paramType", locale) + ": " + text("masterdata.operation.import.required", locale));
            }
            if (row.cell(4).isEmpty()) {
                rowErrors.add(paramLabel("dataType", locale) + ": " + text("masterdata.operation.import.required", locale));
            }
            String unit = null;
            if (!row.cell(5).isEmpty()) {
                unit = dictValue(OperationPermissions.UNIT, row.cell(5));
                if (unit == null) {
                    rowErrors.add(paramLabel("unit", locale) + ": "
                            + text("masterdata.operation.import.badValue", locale, row.cell(5)));
                }
            }
            Integer decimals = parseInt(row.cell(6), "decimals", 0, 6, rowErrors, locale, PARAM_FIELDS);
            Boolean required = parseBoolean(row.cell(7), "required", rowErrors, locale, PARAM_FIELDS);
            Boolean judge = parseBoolean(row.cell(8), "judge", rowErrors, locale, PARAM_FIELDS);
            Boolean spc = parseBoolean(row.cell(9), "spc", rowErrors, locale, PARAM_FIELDS);
            ParamSource source = parse(row.cell(10), OperationPermissions.SOURCE, ParamSource.class, "source",
                    rowErrors, locale, PARAM_FIELDS);
            CollectMode mode = parse(row.cell(11), OperationPermissions.COLLECT_MODE, CollectMode.class,
                    "collectMode", rowErrors, locale, PARAM_FIELDS);
            Boolean special = parseBoolean(row.cell(13), "special", rowErrors, locale, PARAM_FIELDS);
            Map<String, String> names = row.cell(3).isEmpty() ? Map.of() : Map.of(locale.toLanguageTag(), row.cell(3));
            ParamInput input = new ParamInput(null, type, row.cell(2), names, dataType, unit, decimals, required,
                    judge, spc, source, mode, row.cell(12).isEmpty() ? null : row.cell(12), special,
                    row.cell(14).isEmpty() ? null : row.cell(14));
            validator.validate(input).stream()
                    .filter(v -> !(v.getPropertyPath().toString().equals("paramType")
                            || v.getPropertyPath().toString().equals("dataType")))
                    .sorted(Comparator.comparing(v -> PARAM_FIELDS.indexOf(v.getPropertyPath().toString())))
                    .map(v -> paramLabel(v.getPropertyPath().toString(), locale) + ": " + v.getMessage())
                    .forEach(rowErrors::add);
            if (!row.cell(2).isEmpty() && !operation.isEmpty() && !seen.add(operation + "\u0000" + row.cell(2))) {
                rowErrors.add(text("masterdata.operation.import.duplicateParam", locale, operation, row.cell(2)));
            }
            rowErrors.forEach(e -> errors.add(text("platform.import.rowError", locale, row.rowNumber(), e)));
            byOperation.computeIfAbsent(operation, k -> new ArrayList<>()).add(input);
        }
        if (rows.isEmpty()) {
            errors.add(text("masterdata.operation.import.empty", locale));
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        return service.upsertParams(byOperation, locale.toLanguageTag());
    }

    // ---------- 内部 ----------

    /** 字典字段：填编码或当前语言的显示名称都可以。空着返回 null。 */
    private <E extends Enum<E>> E parse(String cell, String dict, Class<E> type, String field, List<String> errors,
                                        Locale locale, List<String> fields) {
        if (cell.isEmpty()) {
            return null;
        }
        String value = dictValue(dict, cell);
        if (value == null) {
            errors.add(label(field, locale, fields) + ": " + text("masterdata.operation.import.badValue", locale, cell));
            return null;
        }
        return Enum.valueOf(type, value);
    }

    private String dictValue(String dict, String cell) {
        return dictionaries.options(dict).stream()
                .filter(o -> o.value().equalsIgnoreCase(cell) || o.label().equals(cell))
                .map(Dictionaries.Option::value).findFirst().orElse(null);
    }

    private Boolean parseBoolean(String cell, String field, List<String> errors, Locale locale, List<String> fields) {
        if (cell.isEmpty()) {
            return null;
        }
        String v = cell.strip().toLowerCase(Locale.ROOT);
        if (v.equals(text("masterdata.operation.yes", locale).toLowerCase(Locale.ROOT)) || Set.of("是", "y", "yes", "true", "1").contains(v)) {
            return true;
        }
        if (v.equals(text("masterdata.operation.no", locale).toLowerCase(Locale.ROOT)) || Set.of("否", "n", "no", "false", "0").contains(v)) {
            return false;
        }
        errors.add(label(field, locale, fields) + ": " + text("masterdata.operation.import.badValue", locale, cell));
        return null;
    }

    private Integer parseInt(String cell, String field, int min, int max, List<String> errors, Locale locale,
                             List<String> fields) {
        if (cell.isEmpty()) {
            return null;
        }
        try {
            // Excel 里的数字可能读成 "10.0"
            double d = Double.parseDouble(cell);
            int value = (int) d;
            if (value == d && value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // 下面统一报错
        }
        errors.add(label(field, locale, fields) + ": " + text("masterdata.operation.import.badNumber", locale, min, max));
        return null;
    }

    private String label(String field, Locale locale, List<String> fields) {
        return fields == PARAM_FIELDS ? paramLabel(field, locale) : fieldLabel(field, locale);
    }

    private String label(String dict, Enum<?> value) {
        return value == null ? null : dictionaries.label(dict, value.name());
    }

    private String yesNo(boolean value, Locale locale) {
        return text(value ? "masterdata.operation.yes" : "masterdata.operation.no", locale);
    }

    /** 当前语言的名称；没有就用其他语言的。 */
    private static String name(Map<String, String> names, Locale locale) {
        String own = names.get(locale.toLanguageTag());
        return own != null ? own : names.values().stream().findFirst().orElse(null);
    }

    private String fieldLabel(String field, Locale locale) {
        return text("masterdata.operation.field." + field, locale);
    }

    private String paramLabel(String field, Locale locale) {
        return text("masterdata.operation.param." + field, locale);
    }

    private String text(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }
}
