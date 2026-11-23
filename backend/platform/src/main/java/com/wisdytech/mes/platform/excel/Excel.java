package com.wisdytech.mes.platform.excel;

import com.wisdytech.mes.platform.BusinessException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 读写 xlsx 文件。
 * <p>
 * 导入按<b>列的位置</b>对应字段，不按表头文字，这样中文用户导出的文件，英文用户也能导入。
 */
public final class Excel {

    /** 导出时保留在内存里的行数，超过的行写到临时文件，避免大批量导出占满内存。 */
    private static final int ROWS_IN_MEMORY = 500;

    private Excel() {
    }

    public static <T> void write(OutputStream out, String sheetName, List<ExcelColumn<T>> columns, Iterable<T> rows)
            throws IOException {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(ROWS_IN_MEMORY)) {
            Sheet sheet = workbook.createSheet(sheetName);
            Row header = sheet.createRow(0);
            CellStyle bold = boldStyle(workbook);
            for (int c = 0; c < columns.size(); c++) {
                Cell cell = header.createCell(c);
                cell.setCellValue(columns.get(c).header());
                cell.setCellStyle(bold);
                sheet.setColumnWidth(c, 20 * 256);
            }
            int r = 1;
            for (T item : rows) {
                Row row = sheet.createRow(r++);
                for (int c = 0; c < columns.size(); c++) {
                    Object value = columns.get(c).value().apply(item);
                    Cell cell = row.createCell(c);
                    if (value instanceof Number number) {
                        cell.setCellValue(number.doubleValue());
                    } else if (value != null) {
                        cell.setCellValue(value.toString());
                    }
                }
            }
            workbook.write(out);
        }
    }

    /**
     * 读取第一个工作表，跳过表头和空行。
     *
     * @param maxRows 数据行数上限，超过就整体拒绝，防止一次导入过多拖慢系统
     */
    public static List<ExcelRow> read(InputStream in, int columnCount, int maxRows) {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();
            List<ExcelRow> rows = new ArrayList<>();
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                List<String> cells = new ArrayList<>(columnCount);
                boolean blank = true;
                for (int c = 0; c < columnCount; c++) {
                    String text = text(formatter, row.getCell(c));
                    blank &= text.isEmpty();
                    cells.add(text);
                }
                if (blank) {
                    continue;
                }
                if (rows.size() == maxRows) {
                    throw new BusinessException("platform.excel.tooManyRows", maxRows);
                }
                rows.add(new ExcelRow(r + 1, cells));
            }
            return rows;
        } catch (IOException | RuntimeException e) {
            if (e instanceof BusinessException business) {
                throw business;
            }
            throw new BusinessException("platform.excel.unreadable");
        }
    }

    /** 日期单元格一律读成 yyyy-MM-dd，不受 Excel 里日期显示格式和电脑语言的影响。 */
    private static String text(DataFormatter formatter, Cell cell) {
        if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        }
        return formatter.formatCellValue(cell).strip();
    }

    private static CellStyle boldStyle(Workbook workbook) {
        Font font = workbook.createFont();
        font.setBold(true);
        CellStyle style = workbook.createCellStyle();
        style.setFont(font);
        return style;
    }
}
