package com.github.enerccio.joi.domain.documents;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The text of a PDF, written page by page into a text file: the PDF is read from a file of the disk with PDFBox's stream cache in
 * temporary files (never the whole document in memory), each page goes out as soon as it is read, and the text stops at a number of
 * characters. Each page starts with a line {@code --- page N of M ---}, so a search finds the page of a match.
 */
public final class PdfText {

    /** The first bytes of every PDF. */
    private static final byte[] MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private PdfText() {
    }

    /** What the conversion found. */
    public record Converted(int pages, long chars, boolean cut, boolean noText) {
    }

    /** Whether the stream starts like a PDF (it reads at most five bytes). */
    public static boolean isPdf(InputStream in) throws IOException {
        byte[] head = in.readNBytes(MAGIC.length);
        return java.util.Arrays.equals(head, MAGIC);
    }

    /** Whether the file starts like a PDF. */
    public static boolean isPdf(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return isPdf(in);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Writes the text of the PDF into {@code out} (replaced), at most {@code maxChars} characters of it.
     *
     * @param name the name of the document for the messages
     * @throws DocumentException when it is not a PDF, is protected with a password or can't be read (a message for the model)
     */
    public static Converted convert(Path pdf, Path out, long maxChars, String name) throws DocumentException {
        if (!isPdf(pdf)) {
            throw new DocumentException(name + " is not a PDF");
        }
        try (PDDocument document = Loader.loadPDF(pdf.toFile(), "", null, null, IOUtils.createTempFileOnlyStreamCache());
             BufferedWriter writer = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            if (document.isEncrypted() && !document.getCurrentAccessPermission().canExtractContent()) {
                throw new DocumentException(name + " does not allow its text to be read (its permissions)");
            }
            int pages = document.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            long written = 0;
            long text = 0;
            boolean cut = false;
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String content = stripper.getText(document).strip();
                text += content.length();
                String block = "--- page " + page + " of " + pages + " ---\n" + content + "\n\n";
                if (written + block.length() > maxChars) {
                    long room = Math.max(0, maxChars - written);
                    writer.write(block, 0, (int) Math.min(room, block.length()));
                    writer.write("\n[The text is cut here, at page " + page + " of " + pages + ": the limit of a document's text is reached.]\n");
                    cut = true;
                    break;
                }
                writer.write(block);
                written += block.length();
            }
            boolean noText = text == 0;
            if (noText) {
                writer.write("[The PDF has " + pages + (pages == 1 ? " page" : " pages")
                        + " but no text in it: it is probably scanned images.]\n");
            }
            return new Converted(pages, written, cut, noText);
        } catch (InvalidPasswordException e) {
            throw new DocumentException(name + " is protected with a password");
        } catch (IOException e) {
            throw new DocumentException(name + " can't be read as a PDF: " + e.getMessage());
        }
    }

    /** A document that can't be read, with a message for the model. */
    public static final class DocumentException extends Exception {
        public DocumentException(String message) {
            super(message);
        }
    }
}
