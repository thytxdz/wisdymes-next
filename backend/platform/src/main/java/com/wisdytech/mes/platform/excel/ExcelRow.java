package com.wisdytech.mes.platform.excel;

import java.util.List;

/**
 * 导入时读到的一行。{@code rowNumber} 是 Excel 里看到的行号（表头是第 1 行），用来告诉用户哪一行有错。
 * 单元格一律读成去掉首尾空格的文字，空单元格是空字符串。
 */
public record ExcelRow(int rowNumber, List<String> cells) {

    public String cell(int index) {
        return index < cells.size() ? cells.get(index) : "";
    }
}
