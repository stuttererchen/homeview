package io.github.stuttererchen.homeview.ui;

import android.graphics.Path;

/**
 * Compact, complete SVG path data parser (supports M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, A/a, Z/z)
 * for Material Design Icons (24x24 viewBox).
 */
public final class SvgPathParser {
    private final String s;
    private final int len;
    private int pos;

    private SvgPathParser(String s) {
        this.s = s;
        this.len = s.length();
        this.pos = 0;
    }

    public static Path parse(String pathData) {
        Path p = new Path();
        if (pathData == null || pathData.isEmpty()) return p;
        new SvgPathParser(pathData).parseInto(p);
        return p;
    }

    private void skipSeparators() {
        while (pos < len) {
            char c = s.charAt(pos);
            if (c == ' ' || c == ',' || c == '\n' || c == '\r' || c == '\t') pos++;
            else break;
        }
    }

    private boolean hasNumber() {
        skipSeparators();
        if (pos >= len) return false;
        char c = s.charAt(pos);
        return (c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.';
    }

    private float nextFloat() {
        skipSeparators();
        int start = pos;
        if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
        boolean hasDot = false;
        while (pos < len) {
            char c = s.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' && !hasDot) {
                hasDot = true;
                pos++;
            } else {
                break;
            }
        }
        if (pos < len && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
            pos++;
            if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
            while (pos < len && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
        }
        if (pos == start) return 0f;
        return Float.parseFloat(s.substring(start, pos));
    }

    private int nextFlag() {
        skipSeparators();
        if (pos >= len) return 0;
        char c = s.charAt(pos++);
        return c == '1' ? 1 : 0;
    }

    private void parseInto(Path path) {
        float cx = 0f, cy = 0f;
        float sx = 0f, sy = 0f;
        float lastCtrlX = 0f, lastCtrlY = 0f;
        char cmd = 0;
        char prevCmd = 0;

        while (pos < len) {
            skipSeparators();
            if (pos >= len) break;
            char ch = s.charAt(pos);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) {
                cmd = ch;
                pos++;
            } else if (cmd == 0) {
                break;
            }

            switch (cmd) {
                case 'M':
                case 'm': {
                    boolean first = true;
                    while (hasNumber()) {
                        float x = nextFloat();
                        float y = nextFloat();
                        if (cmd == 'm') { x += cx; y += cy; }
                        if (first) {
                            path.moveTo(x, y);
                            sx = x; sy = y;
                            first = false;
                        } else {
                            path.lineTo(x, y);
                        }
                        cx = x; cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'L':
                case 'l': {
                    while (hasNumber()) {
                        float x = nextFloat();
                        float y = nextFloat();
                        if (cmd == 'l') { x += cx; y += cy; }
                        path.lineTo(x, y);
                        cx = x; cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'H':
                case 'h': {
                    while (hasNumber()) {
                        float x = nextFloat();
                        if (cmd == 'h') x += cx;
                        path.lineTo(x, cy);
                        cx = x;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'V':
                case 'v': {
                    while (hasNumber()) {
                        float y = nextFloat();
                        if (cmd == 'v') y += cy;
                        path.lineTo(cx, y);
                        cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'C':
                case 'c': {
                    while (hasNumber()) {
                        float x1 = nextFloat(), y1 = nextFloat();
                        float x2 = nextFloat(), y2 = nextFloat();
                        float x = nextFloat(), y = nextFloat();
                        if (cmd == 'c') {
                            x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy;
                        }
                        path.cubicTo(x1, y1, x2, y2, x, y);
                        lastCtrlX = x2; lastCtrlY = y2;
                        cx = x; cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'S':
                case 's': {
                    while (hasNumber()) {
                        float x1 = cx, y1 = cy;
                        if (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') {
                            x1 = 2 * cx - lastCtrlX;
                            y1 = 2 * cy - lastCtrlY;
                        }
                        float x2 = nextFloat(), y2 = nextFloat();
                        float x = nextFloat(), y = nextFloat();
                        if (cmd == 's') {
                            x2 += cx; y2 += cy; x += cx; y += cy;
                        }
                        path.cubicTo(x1, y1, x2, y2, x, y);
                        lastCtrlX = x2; lastCtrlY = y2;
                        cx = x; cy = y;
                        prevCmd = cmd;
                    }
                    break;
                }
                case 'Q':
                case 'q': {
                    while (hasNumber()) {
                        float x1 = nextFloat(), y1 = nextFloat();
                        float x = nextFloat(), y = nextFloat();
                        if (cmd == 'q') { x1 += cx; y1 += cy; x += cx; y += cy; }
                        path.quadTo(x1, y1, x, y);
                        lastCtrlX = x1; lastCtrlY = y1;
                        cx = x; cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'T':
                case 't': {
                    while (hasNumber()) {
                        float x1 = cx, y1 = cy;
                        if (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') {
                            x1 = 2 * cx - lastCtrlX;
                            y1 = 2 * cy - lastCtrlY;
                        }
                        float x = nextFloat(), y = nextFloat();
                        if (cmd == 't') { x += cx; y += cy; }
                        path.quadTo(x1, y1, x, y);
                        lastCtrlX = x1; lastCtrlY = y1;
                        cx = x; cy = y;
                        prevCmd = cmd;
                    }
                    break;
                }
                case 'A':
                case 'a': {
                    while (hasNumber()) {
                        float rx = nextFloat();
                        float ry = nextFloat();
                        float rot = nextFloat();
                        int largeArc = nextFlag();
                        int sweep = nextFlag();
                        float x = nextFloat();
                        float y = nextFloat();
                        if (cmd == 'a') { x += cx; y += cy; }
                        drawArc(path, cx, cy, x, y, rx, ry, rot, largeArc != 0, sweep != 0);
                        cx = x; cy = y;
                    }
                    prevCmd = cmd;
                    break;
                }
                case 'Z':
                case 'z': {
                    path.close();
                    cx = sx; cy = sy;
                    prevCmd = cmd;
                    break;
                }
                default:
                    pos++;
                    break;
            }
        }
    }

    /**
     * Exact SVG elliptical arc to cubic Bezier segments (W3C SVG 1.1 F.6.5/F.6.6).
     */
    private static void drawArc(Path p, double x0, double y0, double x1, double y1,
                                double rx, double ry, double angleDeg, boolean largeArc, boolean sweep) {
        if (x0 == x1 && y0 == y1) return;
        rx = Math.abs(rx);
        ry = Math.abs(ry);
        if (rx < 1e-6 || ry < 1e-6) {
            p.lineTo((float) x1, (float) y1);
            return;
        }
        double phi = Math.toRadians(angleDeg);
        double cosPhi = Math.cos(phi);
        double sinPhi = Math.sin(phi);

        double dx2 = (x0 - x1) * 0.5;
        double dy2 = (y0 - y1) * 0.5;
        double x1p = cosPhi * dx2 + sinPhi * dy2;
        double y1p = -sinPhi * dx2 + cosPhi * dy2;

        double rxSq = rx * rx;
        double rySq = ry * ry;
        double x1pSq = x1p * x1p;
        double y1pSq = y1p * y1p;

        double lambda = x1pSq / rxSq + y1pSq / rySq;
        if (lambda > 1.0) {
            double s = Math.sqrt(lambda);
            rx *= s;
            ry *= s;
            rxSq = rx * rx;
            rySq = ry * ry;
        }

        double num = Math.max(0.0, rxSq * rySq - rxSq * y1pSq - rySq * x1pSq);
        double den = rxSq * y1pSq + rySq * x1pSq;
        double coef = (den == 0.0) ? 0.0 : Math.sqrt(num / den);
        if (largeArc == sweep) coef = -coef;

        double cxp = coef * (rx * y1p / ry);
        double cyp = coef * (-ry * x1p / rx);

        double cx = cosPhi * cxp - sinPhi * cyp + (x0 + x1) * 0.5;
        double cy = sinPhi * cxp + cosPhi * cyp + (y0 + y1) * 0.5;

        double ux = (x1p - cxp) / rx;
        double uy = (y1p - cyp) / ry;
        double vx = (-x1p - cxp) / rx;
        double vy = (-y1p - cyp) / ry;

        double theta1 = vecAngle(1.0, 0.0, ux, uy);
        double dTheta = vecAngle(ux, uy, vx, vy);
        if (!sweep && dTheta > 0) dTheta -= 2.0 * Math.PI;
        else if (sweep && dTheta < 0) dTheta += 2.0 * Math.PI;

        int segs = (int) Math.ceil(Math.abs(dTheta) / (Math.PI * 0.5));
        if (segs < 1) segs = 1;
        double delta = dTheta / segs;
        double alpha = Math.sin(delta) * (Math.sqrt(4.0 + 3.0 * Math.pow(Math.tan(delta * 0.5), 2)) - 1.0) / 3.0;

        double t1 = theta1;
        double cosT1 = Math.cos(t1), sinT1 = Math.sin(t1);
        double px1 = cx + rx * cosPhi * cosT1 - ry * sinPhi * sinT1;
        double py1 = cy + rx * sinPhi * cosT1 + ry * cosPhi * sinT1;

        for (int i = 0; i < segs; i++) {
            double t2 = t1 + delta;
            double cosT2 = Math.cos(t2), sinT2 = Math.sin(t2);
            double px2 = cx + rx * cosPhi * cosT2 - ry * sinPhi * sinT2;
            double py2 = cy + rx * sinPhi * cosT2 + ry * cosPhi * sinT2;

            double dx1 = -rx * cosPhi * sinT1 - ry * sinPhi * cosT1;
            double dy1 = -rx * sinPhi * sinT1 + ry * cosPhi * cosT1;
            double dx2s = -rx * cosPhi * sinT2 - ry * sinPhi * cosT2;
            double dy2s = -rx * sinPhi * sinT2 + ry * cosPhi * cosT2;

            p.cubicTo(
                    (float) (px1 + alpha * dx1), (float) (py1 + alpha * dy1),
                    (float) (px2 - alpha * dx2s), (float) (py2 - alpha * dy2s),
                    (float) px2, (float) py2
            );

            t1 = t2;
            cosT1 = cosT2;
            sinT1 = sinT2;
            px1 = px2;
            py1 = py2;
        }
    }

    private static double vecAngle(double ux, double uy, double vx, double vy) {
        double dot = ux * vx + uy * vy;
        double mag = Math.sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy));
        double cos = (mag == 0.0) ? 1.0 : Math.max(-1.0, Math.min(1.0, dot / mag));
        double angle = Math.acos(cos);
        return (ux * vy - uy * vx < 0) ? -angle : angle;
    }
}
