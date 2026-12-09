// Gráfico destacado de Google Play (1024×500): fondo azul, icono y nombre.
// Uso: swift Play/graficos/make-feature.swift Icon/icon-1024.png Play/graficos/destacado-1024x500.png
import AppKit
let W: CGFloat = 1024, H: CGFloat = 500
let out = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(W), pixelsHigh: Int(H), bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: out)
NSGradient(colors: [NSColor(red: 0.04, green: 0.09, blue: 0.22, alpha: 1),
                    NSColor(red: 0.07, green: 0.25, blue: 0.55, alpha: 1),
                    NSColor(red: 0.10, green: 0.62, blue: 0.70, alpha: 1)])!
    .draw(in: NSRect(x: 0, y: 0, width: W, height: H), angle: -20)
let icon = NSImage(contentsOfFile: CommandLine.arguments[1])!
let s: CGFloat = 300
let r = NSRect(x: 70, y: (H - s) / 2, width: s, height: s)
NSGraphicsContext.saveGraphicsState()
NSBezierPath(roundedRect: r, xRadius: 66, yRadius: 66).addClip()
icon.draw(in: r)
NSGraphicsContext.restoreGraphicsState()
func text(_ t: String, _ size: CGFloat, _ weight: NSFont.Weight, _ y: CGFloat) {
    let a: [NSAttributedString.Key: Any] = [.font: NSFont.systemFont(ofSize: size, weight: weight), .foregroundColor: NSColor.white]
    NSAttributedString(string: t, attributes: a).draw(at: NSPoint(x: 420, y: y))
}
text("Resguardo", 84, .heavy, 255)
text("Tus documentos, seguros y al día", 30, .semibold, 200)
text("Your documents, safe and up to date", 30, .semibold, 160)
NSGraphicsContext.restoreGraphicsState()
try! out.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: CommandLine.arguments[2]))
