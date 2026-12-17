package io.mioasis.document.pdf;

import org.apache.fop.apps.FOUserAgent;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.MimeConstants;
import org.apache.fop.render.intermediate.IFContext;
import org.apache.fop.render.intermediate.IFParser;
import org.apache.fop.render.intermediate.IFSerializer;
import org.apache.fop.render.intermediate.IFUtil;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Composes images around each page's ordinary paint operations after FOP has paginated the flow. */
final class PdfOverlayLayers {
    private static final String IF = "http://xmlgraphics.apache.org/fop/intermediate";
    private static final String XLINK = "http://www.w3.org/1999/xlink";
    private static final double UNITS_PER_MM = 72_000.0 / 25.4;
    private static final Pattern TRANSLATE = Pattern.compile("translate\\((-?[0-9]+)(?:[, ]+(-?[0-9]+))?\\)");

    private PdfOverlayLayers() {}

    static void render(FopFactory factory, FoDocumentBuilder.Layout layout, OutputStream output) throws Exception {
        FOUserAgent agent = factory.newFOUserAgent();
        var handler = agent.getRendererFactory().createDocumentHandler(agent, MimeConstants.MIME_PDF);
        var serializer = new IFSerializer(new IFContext(agent));
        serializer.mimicDocumentHandler(handler);
        agent.setDocumentHandlerOverride(serializer);
        var intermediate = new ByteArrayOutputStream();
        var fop = factory.newFop(MimeConstants.MIME_FOP_IF, agent, intermediate);
        PdfRenderer.parseFo(layout.fo(), fop.getDefaultHandler());

        var parser = DocumentBuilderFactory.newDefaultNSInstance();
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parser.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var document = parser.newDocumentBuilder().parse(new ByteArrayInputStream(intermediate.toByteArray()));
        Map<String, FoContext.Overlay> overlays = new HashMap<>();
        for (var overlay : layout.overlays()) overlays.put(overlay.id(), overlay);
        var pages = document.getElementsByTagNameNS(IF, "page");
        for (int i = 0; i < pages.getLength(); i++) paintPage((Element) pages.item(i), overlays);

        handler.setResult(new StreamResult(output));
        IFUtil.setupFonts(handler);
        new IFParser().parse(new DOMSource(document), handler, agent);
    }

    private static void paintPage(Element page, Map<String, FoContext.Overlay> overlays) {
        var content = (Element) page.getElementsByTagNameNS(IF, "content").item(0);
        if (content == null) return;
        var ids = content.getElementsByTagNameNS(IF, "id");
        var markers = new ArrayList<Element>();
        for (int i = 0; i < ids.getLength(); i++) {
            var id = (Element) ids.item(i);
            if (overlays.containsKey(id.getAttribute("name"))) markers.add(id);
        }
        var paints = new ArrayList<Paint>();
        for (Element id : markers) {
            var text = markerText(id);
            if (text == null) throw new IllegalStateException("PDF_IMAGE_MARKER_MISSING: " + id.getAttribute("name"));
            var overlay = overlays.get(id.getAttribute("name"));
            paints.add(new Paint(overlay, coordinates(text, content)));
            text.getParentNode().removeChild(text);
            id.getParentNode().removeChild(id);
        }
        paints.sort(Comparator.comparingLong(paint -> paint.overlay().order()));
        Node original = content.getFirstChild();
        for (var paint : paints) {
            Element image = image(page, paint);
            if (paint.overlay().placement().layer().equals("behind")) content.insertBefore(image, original);
            else content.appendChild(image);
        }
    }

    private static Element markerText(Element id) {
        for (Node node = id.getNextSibling(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element element)) continue;
            if ("text".equals(element.getLocalName())) return element;
            if (!"font".equals(element.getLocalName())) break;
        }
        return null;
    }

    private static Point coordinates(Element text, Element content) {
        long x = Long.parseLong(text.getAttribute("x"));
        long y = Long.parseLong(text.getAttribute("y"));
        for (Node node = text.getParentNode(); node != content; node = node.getParentNode()) {
            var transform = TRANSLATE.matcher(((Element) node).getAttribute("transform"));
            while (transform.find()) {
                x += Long.parseLong(transform.group(1));
                if (transform.group(2) != null) y += Long.parseLong(transform.group(2));
            }
        }
        return new Point(x, y);
    }

    private static Element image(Element page, Paint paint) {
        var overlay = paint.overlay();
        var p = overlay.placement();
        var image = overlay.image();
        boolean pageAnchor = p.anchor().equals("page");
        double width = pageAnchor ? Long.parseLong(page.getAttribute("width")) / UNITS_PER_MM : overlay.anchorWidthMm();
        double height = pageAnchor ? Long.parseLong(page.getAttribute("height")) / UNITS_PER_MM : 0;
        long x = (pageAnchor ? 0 : paint.origin().x()) + Math.round(UNITS_PER_MM * p.leftMm(width, image.widthMm()));
        long y = (pageAnchor ? 0 : paint.origin().y()) + Math.round(UNITS_PER_MM * p.topMm(height, image.heightMm()));
        var element = page.getOwnerDocument().createElementNS(IF, "image");
        element.setAttribute("x", Long.toString(x));
        element.setAttribute("y", Long.toString(y));
        element.setAttribute("width", Long.toString(Math.round(image.widthMm() * UNITS_PER_MM)));
        element.setAttribute("height", Long.toString(Math.round(image.heightMm() * UNITS_PER_MM)));
        element.setAttributeNS(XLINK, "xlink:href", "data:" + image.mime() + ";base64,"
            + Base64.getEncoder().encodeToString(image.bytes()));
        return element;
    }

    private record Point(long x, long y) {}
    private record Paint(FoContext.Overlay overlay, Point origin) {}
}
