package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.masterdata.material.MaterialDtos.CreateMaterial;
import com.wisdytech.mes.masterdata.material.MaterialDtos.ImportResult;
import com.wisdytech.mes.masterdata.material.MaterialDtos.MaterialView;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 物料的 Excel 导入导出。
 * <p>
 * 列的顺序固定（见 {@link #FIELDS}），表头按用户语言显示。导入按列的位置读取，
 * 物料类型和"是否启用"两列中英文写法都认。
 * 导入时先校验全部行，有任何错误就整批不导入，并告诉用户每一行错在哪里。
 */
@Component
class MaterialExcel {

    /** Excel 的列，顺序就是文件里的列顺序。 */
    static final List<String> FIELDS = List.of("code", "name", "spec", "type", "unit", "enabled", "remark");

    private static final List<Locale> LABEL_LOCALES = List.of(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH);

    private final MaterialService service;
    private final FileDecryptor decryptor;
    private final Validator validator;
    private final MessageSource messages;
    private final int maxImportRows;

    MaterialExcel(MaterialService service, FileDecryptor decryptor, Validator validator, MessageSource messages,
                  @Value("${wisdymes.excel.max-import-rows:5000}") int maxImportRows) {
        this.service = service;
        this.decryptor = decryptor;
        this.validator = validator;
        this.messages = messages;
        this.maxImportRows = maxImportRows;
    }

    void export(List<MaterialView> materials, OutputStream out) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<Function<MaterialView, ?>> values = List.of(
                MaterialView::code, MaterialView::name, MaterialView::spec,
                m -> typeLabel(m.type(), locale), MaterialView::unit,
                m -> yesNo(m.enabled(), locale), MaterialView::remark);
        List<ExcelColumn<MaterialView>> columns = new ArrayList<>();
        for (int i = 0; i < FIELDS.size(); i++) {
            columns.add(new ExcelColumn<>(fieldLabel(FIELDS.get(i), locale), values.get(i)));
        }
        Excel.write(out, text("masterdata.material.sheet", locale), columns, materials);
    }

    ImportResult importFile(String filename, InputStream content) throws IOException {
        Locale locale = LocaleContextHolder.getLocale();
        List<ExcelRow> rows = Excel.read(decryptor.decrypt(filename, content), FIELDS.size(), maxImportRows);
        List<String> errors = new ArrayList<>();
        List<CreateMaterial> materials = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        for (ExcelRow row : rows) {
            List<String> rowErrors = new ArrayList<>();
            MaterialType type = parseType(row.cell(3));
            if (type == null && !row.cell(3).isEmpty()) {
                rowErrors.add(fieldLabel("type", locale) + ": "
                        + text("masterdata.material.import.badType", locale, row.cell(3)));
            }
            Boolean enabled = parseYesNo(row.cell(5));
            if (enabled == null) {
                rowErrors.add(fieldLabel("enabled", locale) + ": "
                        + text("masterdata.material.import.badYesNo", locale, row.cell(5)));
            }
            CreateMaterial material = new CreateMaterial(row.cell(0), row.cell(1), row.cell(2), type,
                    row.cell(4), enabled, row.cell(6), null);
            validator.validate(material).stream()
                    // 类型填错时上面已经报过了，不再重复报"不能为空"
                    .filter(v -> !(v.getPropertyPath().toString().equals("type") && !row.cell(3).isEmpty()))
                    .sorted(Comparator.comparing(v -> FIELDS.indexOf(v.getPropertyPath().toString())))
                    .map(v -> fieldLabel(v.getPropertyPath().toString(), locale) + ": " + v.getMessage())
                    .forEach(rowErrors::add);
            if (!material.code().isEmpty() && !seenCodes.add(material.code())) {
                rowErrors.add(text("masterdata.material.import.duplicateInFile", locale, material.code()));
            }
            rowErrors.forEach(e -> errors.add(text("platform.import.rowError", locale, row.rowNumber(), e)));
            materials.add(material);
        }
        if (rows.isEmpty()) {
            errors.add(text("masterdata.material.import.empty", locale));
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        return service.upsert(materials);
    }

    private String fieldLabel(String field, Locale locale) {
        return text("masterdata.material.field." + field, locale);
    }

    private String typeLabel(MaterialType type, Locale locale) {
        return text("masterdata.material.type." + type.name(), locale);
    }

    private String yesNo(boolean value, Locale locale) {
        return text(value ? "masterdata.common.yes" : "masterdata.common.no", locale);
    }

    /** 认编码（RAW）和中英文名称（原材料、Raw material）。 */
    private MaterialType parseType(String cell) {
        for (MaterialType type : MaterialType.values()) {
            if (type.name().equalsIgnoreCase(cell)) {
                return type;
            }
            for (Locale locale : LABEL_LOCALES) {
                if (typeLabel(type, locale).equalsIgnoreCase(cell)) {
                    return type;
                }
            }
        }
        return null;
    }

    /** 空单元格按"启用"处理；认 是/否、Yes/No、true/false、1/0。 */
    private Boolean parseYesNo(String cell) {
        if (cell.isEmpty()) {
            return true;
        }
        Map<String, Boolean> accepted = new HashMap<>(Map.of("true", true, "false", false,
                "1", true, "0", false));
        for (Locale locale : LABEL_LOCALES) {
            accepted.put(yesNo(true, locale).toLowerCase(Locale.ROOT), true);
            accepted.put(yesNo(false, locale).toLowerCase(Locale.ROOT), false);
        }
        return accepted.get(cell.toLowerCase(Locale.ROOT));
    }

    private String text(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }
}
