package financeiro;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Font;

/** 1.34.0 - Cores e fontes dos relatórios em PDF (as mesmas do VendasNFe). */
final class DocumentoComercial {
    private DocumentoComercial() { }

    static final BaseColor MARINHO = new BaseColor(0x0B, 0x25, 0x45);
    static final BaseColor MARINHO_CLARO = new BaseColor(0x1D, 0x4E, 0x89);
    static final BaseColor CINZA = new BaseColor(0x6B, 0x72, 0x80);
    static final BaseColor LINHA = new BaseColor(0xD9, 0xDE, 0xE6);
    static final Font MINI = new Font(Font.FontFamily.HELVETICA, 6.5f, Font.NORMAL, CINZA);
}
