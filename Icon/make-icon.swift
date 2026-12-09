// Dibuja el icono de Resguardo: documento blanco con una huella azul-verde sobre fondo azul noche.
// Uso: swift Icon/make-icon.swift Icon
//   crea Icon/icon-1024.png (iPhone/Android, cuadrado completo) e Icon/icon-mac-1024.png (Mac, con margen y esquinas).
import AppKit

func rgb(_ hex: UInt32, _ a: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: a)
}

func gradient(_ a: UInt32, _ b: UInt32) -> CGGradient {
    CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [rgb(a), rgb(b)] as CFArray, locations: [0, 1])!
}

/// Dibuja el icono en un lienzo de 1024 con coordenadas de arriba hacia abajo (el contexto ya viene volteado).
/// Documento blanco con una huella azul-verde sobre fondo azul noche: tus documentos, protegidos con tu huella.
func drawIcon(_ c: CGContext) {
    // Fondo
    c.drawLinearGradient(gradient(0x121B30, 0x26385C), start: .zero, end: CGPoint(x: 0, y: 1024), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])

    // Documento con la esquina doblada
    let doc = CGMutablePath()
    doc.move(to: CGPoint(x: 300, y: 190))
    doc.addLine(to: CGPoint(x: 610, y: 190))
    doc.addLine(to: CGPoint(x: 724, y: 304))
    doc.addLine(to: CGPoint(x: 724, y: 834))
    doc.addLine(to: CGPoint(x: 300, y: 834))
    doc.closeSubpath()
    c.saveGState()
    c.setShadow(offset: CGSize(width: 0, height: 16), blur: 34, color: rgb(0x000000, 0.4))
    c.setFillColor(rgb(0xFFFFFF)); c.addPath(doc); c.fillPath()
    c.restoreGState()
    let fold = CGMutablePath()
    fold.move(to: CGPoint(x: 610, y: 190)); fold.addLine(to: CGPoint(x: 610, y: 304)); fold.addLine(to: CGPoint(x: 724, y: 304)); fold.closeSubpath()
    c.setFillColor(rgb(0xC9D6EA)); c.addPath(fold); c.fillPath()
    c.addPath(CGPath(roundedRect: CGRect(x: 352, y: 250, width: 180, height: 22), cornerWidth: 11, cornerHeight: 11, transform: nil))
    c.fillPath()

    // Huella: anillos cortados, con degradado azul → verde, dentro del documento
    let rings: [(CGFloat, [CGFloat])] = [
        (44, [200, 80]), (96, [380, 70, 90, 60]), (148, [560, 80, 180, 110]),
        (200, [300, 90, 520, 120, 120, 100]), (252, [420, 140, 380, 220, 240, 180]),
    ]
    let print = CGMutablePath()
    for (r, dash) in rings {
        let circle = CGPath(ellipseIn: CGRect(x: 512 - r, y: 560 - r, width: 2 * r, height: 2 * r), transform: nil)
        print.addPath(circle.copy(dashingWithPhase: 0, lengths: dash).copy(strokingWithWidth: 24, lineCap: .round, lineJoin: .round, miterLimit: 10))
    }
    c.saveGState()
    c.addPath(doc); c.clip()
    c.addPath(print); c.clip()
    c.drawLinearGradient(gradient(0x1C8BF0, 0x2CC98A), start: CGPoint(x: 260, y: 308), end: CGPoint(x: 764, y: 812), options: [])
    c.restoreGState()
}

func render(_ size: Int, mac: Bool) -> Data {
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    let c = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: cs,
                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    let k = CGFloat(size) / 1024
    c.translateBy(x: 0, y: CGFloat(size)); c.scaleBy(x: k, y: -k)   // coordenadas de arriba hacia abajo
    if mac {
        // Mac: el icono va en un cuadro redondeado de 824 con margen y sombra suave.
        let box = CGRect(x: 100, y: 100, width: 824, height: 824)
        let shape = CGPath(roundedRect: box, cornerWidth: 185, cornerHeight: 185, transform: nil)
        c.saveGState()
        c.setShadow(offset: CGSize(width: 0, height: 12), blur: 24, color: rgb(0x000000, 0.3))
        c.setFillColor(rgb(0x121B30)); c.addPath(shape); c.fillPath()
        c.restoreGState()
        c.saveGState()
        c.addPath(shape); c.clip()
        c.translateBy(x: 100, y: 100); c.scaleBy(x: 824 / 1024, y: 824 / 1024)
        drawIcon(c)
        c.restoreGState()
    } else {
        drawIcon(c)
    }
    let rep = NSBitmapImageRep(cgImage: c.makeImage()!)
    return rep.representation(using: .png, properties: [:])!
}

let dir = URL(fileURLWithPath: CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "Icon")
try! render(1024, mac: false).write(to: dir.appendingPathComponent("icon-1024.png"))
try! render(1024, mac: true).write(to: dir.appendingPathComponent("icon-mac-1024.png"))
print("listo: icon-1024.png e icon-mac-1024.png")
