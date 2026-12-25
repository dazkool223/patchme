package bench;

import java.io.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class Sheets {
    @PostMapping("/sheets/first")
    String first(InputStream body) throws Exception {
        Workbook book = WorkbookFactory.create(body);
        return book.getSheetAt(0).getRow(0).getCell(0).getStringCellValue();
    }

    @PostMapping("/sheets/type")
    String type(InputStream body) throws Exception {
        Cell cell = new XSSFWorkbook(body).getSheetAt(0).getRow(0).getCell(0);
        switch (cell.getCellTypeEnum()) {
            case NUMERIC:
                return "number";
            default:
                return "text";
        }
    }

    @PostMapping("/sheets/is-text")
    boolean isText(InputStream body) throws Exception {
        Cell cell = new XSSFWorkbook(body).getSheetAt(0).getRow(0).getCell(0);
        int type = cell.getCellType();
        return type == 1;
    }

    @PostMapping("/sheets/formula")
    double formula(InputStream body) throws Exception {
        Workbook book = new XSSFWorkbook(body);
        FormulaEvaluator evaluator = book.getCreationHelper().createFormulaEvaluator();
        return evaluator.evaluate(book.getSheetAt(0).getRow(0).getCell(0)).getNumberValue();
    }

    @GetMapping("/sheets/style")
    void style() {
        Workbook book = new XSSFWorkbook();
        CellStyle style = book.createCellStyle();
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setFillForegroundColor(IndexedColors.YELLOW.getIndex());
    }

    @GetMapping("/sheets/old-style")
    void oldStyle() {
        CellStyle style = new HSSFWorkbook().createCellStyle();
        style.setWrapText(true);
        short alignment = style.getAlignment();
        System.out.println(alignment);
    }

    @GetMapping("/sheets/font")
    void font() {
        Font font = new XSSFWorkbook().createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 12);
    }

    @GetMapping("/sheets/old-font")
    void oldFont() {
        Font font = new HSSFWorkbook().createFont();
        short index = font.getIndex();
        System.out.println(index);
    }

    @GetMapping("/sheets/write")
    byte[] write() throws IOException {
        SXSSFWorkbook book = new SXSSFWorkbook(100);
        Row row = book.createSheet("a").createRow(0);
        row.createCell(0).setCellValue("b");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out);
        return out.toByteArray();
    }

    @GetMapping("/sheets/merge")
    int merge() {
        return new XSSFWorkbook().createSheet().addMergedRegion(new CellRangeAddress(0, 0, 0, 2));
    }

    @GetMapping("/sheets/empty")
    void empty() {
        Cell cell = new XSSFWorkbook().createSheet().createRow(0).createCell(0);
        cell.setCellType(CellType.BLANK);
    }

    @GetMapping("/sheets/color")
    byte[] color() {
        return new XSSFColor(java.awt.Color.RED).getRGB();
    }

    @PostMapping("/sheets/missing")
    boolean missing(InputStream body) throws Exception {
        Row row = new XSSFWorkbook(body).getSheetAt(0).getRow(0);
        return row.getCell(3, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL) == null;
    }
}
