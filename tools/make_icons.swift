#!/usr/bin/env swift
// Generates the Android launcher icons matching the canonical iOS Routeline icon
// (a route with three stops and a live bus with pulse rings on a deep blue gradient):
//
//   swift tools/make_icons.swift [app/src/main/res]
//
// Outputs:
//   - drawable/ic_launcher_background.xml   (108dp linear gradient matching iOS light)
//   - drawable/ic_launcher_foreground.xml   (108dp vector scaled into the 66/108 safe zone)
//   - drawable/ic_launcher_monochrome.xml   (108dp Android 13+ themed icon matching iOS tinted)
//   - mipmap-anydpi-v26/ic_launcher.xml
//   - mipmap-anydpi-v26/ic_launcher_round.xml
//   - mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png        (full-bleed square/rounded fallback)
//   - mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_round.png  (circular fallback)
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let baseSize: CGFloat = 1024

func rgb(_ hex: UInt32, _ alpha: CGFloat = 1) -> CGColor {
  CGColor(
    red: CGFloat((hex >> 16) & 0xFF) / 255,
    green: CGFloat((hex >> 8) & 0xFF) / 255,
    blue: CGFloat(hex & 0xFF) / 255,
    alpha: alpha
  )
}

// Canonical route geometry from iOS make_icon.swift (1024 x 1024 coordinate space, top-left origin)
let p0 = CGPoint(x: 190, y: 800)
let seg1 = (c1: CGPoint(x: 190, y: 560), c2: CGPoint(x: 330, y: 560), end: CGPoint(x: 520, y: 560))
let seg2 = (c1: CGPoint(x: 760, y: 560), c2: CGPoint(x: 600, y: 250), end: CGPoint(x: 840, y: 230))

func bezier(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, _ d: CGPoint, _ t: CGFloat) -> CGPoint {
  let u = 1 - t
  return CGPoint(
    x: u * u * u * a.x + 3 * u * u * t * b.x + 3 * u * t * t * c.x + t * t * t * d.x,
    y: u * u * u * a.y + 3 * u * u * t * b.y + 3 * u * t * t * c.y + t * t * t * d.y
  )
}

let busPt = bezier(seg1.end, seg2.c1, seg2.c2, seg2.end, 0.46)

func fmt(_ v: CGFloat) -> String {
  String(format: "%.3f", Double(v))
}

/// Maps a point in the 1024x1024 iOS canvas into the 108x108 Android adaptive icon viewport,
/// centered inside the 66dp circular safe zone (margin 21dp on every side).
let safeScale: CGFloat = 66.0 / baseSize
let safeOffset: CGFloat = 21.0

func mapPt(_ p: CGPoint) -> CGPoint {
  CGPoint(x: safeOffset + p.x * safeScale, y: safeOffset + p.y * safeScale)
}

func circlePath(center: CGPoint, radius: CGFloat) -> String {
  let cy = fmt(center.y)
  let r = fmt(radius)
  let left = fmt(center.x - radius)
  return "M\(left),\(cy)a\(r),\(r) 0 1,0 \(fmt(radius * 2)),0a\(r),\(r) 0 1,0 -\(fmt(radius * 2)),0"
}

/// Even-odd annulus path (outer circle minus inner circle) so monochrome icons leave
/// stop interiors and the bus core cleanly transparent for the system themed background.
func ringPath(center: CGPoint, outerRadius: CGFloat, innerRadius: CGFloat) -> String {
  "\(circlePath(center: center, radius: outerRadius)) \(circlePath(center: center, radius: innerRadius))"
}

func generateBackgroundXML() -> String {
  """
  <?xml version="1.0" encoding="utf-8"?>
  <vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
      <aapt:attr name="android:fillColor">
        <gradient
          android:type="linear"
          android:startX="0"
          android:startY="0"
          android:endX="108"
          android:endY="108"
          android:startColor="#FF2F80ED"
          android:endColor="#FF0B2E83" />
      </aapt:attr>
    </path>
  </vector>
  """
}

func generateForegroundXML() -> String {
  let mp0 = mapPt(p0)
  let mc11 = mapPt(seg1.c1)
  let mc12 = mapPt(seg1.c2)
  let me1 = mapPt(seg1.end)
  let mc21 = mapPt(seg2.c1)
  let mc22 = mapPt(seg2.c2)
  let me2 = mapPt(seg2.end)
  let mbus = mapPt(busPt)

  let routeD = "M\(fmt(mp0.x)),\(fmt(mp0.y))"
    + "C\(fmt(mc11.x)),\(fmt(mc11.y)) \(fmt(mc12.x)),\(fmt(mc12.y)) \(fmt(me1.x)),\(fmt(me1.y))"
    + "C\(fmt(mc21.x)),\(fmt(mc21.y)) \(fmt(mc22.x)),\(fmt(mc22.y)) \(fmt(me2.x)),\(fmt(me2.y))"

  let casingW = fmt(96.0 * safeScale)
  let routeW = fmt(68.0 * safeScale)
  let stopR: CGFloat = 46.0 * safeScale
  let stopRingW = fmt(22.0 * safeScale)
  let pulseOuterR: CGFloat = 215.0 * safeScale
  let pulseInnerR: CGFloat = 150.0 * safeScale
  let pulseW = fmt(14.0 * safeScale)
  let busShadowCenter = CGPoint(x: mbus.x, y: mbus.y + 10.0 * safeScale)
  let busShadowR: CGFloat = 104.0 * safeScale
  let busR: CGFloat = 92.0 * safeScale
  let busCoreR: CGFloat = 42.0 * safeScale

  var stopPaths = ""
  for stop in [mp0, me1, me2] {
    let d = circlePath(center: stop, radius: stopR)
    stopPaths += """
      <path
        android:pathData="\(d)"
        android:fillColor="#FFFFFFFF"
        android:strokeColor="#FF0B2E83"
        android:strokeWidth="\(stopRingW)" />

    """
  }

  return """
  <?xml version="1.0" encoding="utf-8"?>
  <vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Route casing and white path -->
    <path
      android:pathData="\(routeD)"
      android:strokeColor="#59061B52"
      android:strokeWidth="\(casingW)"
      android:strokeLineCap="round"
      android:strokeLineJoin="round" />
    <path
      android:pathData="\(routeD)"
      android:strokeColor="#FFFFFFFF"
      android:strokeWidth="\(routeW)"
      android:strokeLineCap="round"
      android:strokeLineJoin="round" />

    <!-- Three route stops -->
  \(stopPaths)  <!-- Live bus pulse rings -->
    <path
      android:pathData="\(circlePath(center: mbus, radius: pulseOuterR))"
      android:strokeColor="#29FFFFFF"
      android:strokeWidth="\(pulseW)" />
    <path
      android:pathData="\(circlePath(center: mbus, radius: pulseInnerR))"
      android:strokeColor="#4DFFFFFF"
      android:strokeWidth="\(pulseW)" />

    <!-- Soft drop shadow under live bus -->
    <path android:pathData="\(circlePath(center: busShadowCenter, radius: busShadowR))">
      <aapt:attr name="android:fillColor">
        <gradient
          android:type="radial"
          android:centerX="\(fmt(busShadowCenter.x))"
          android:centerY="\(fmt(busShadowCenter.y))"
          android:gradientRadius="\(fmt(busShadowR))">
          <item android:offset="0.65" android:color="#4D000000" />
          <item android:offset="1.0" android:color="#00000000" />
        </gradient>
      </aapt:attr>
    </path>

    <!-- Live bus amber disc and white core -->
    <path
      android:pathData="\(circlePath(center: mbus, radius: busR))"
      android:fillColor="#FFFFB020" />
    <path
      android:pathData="\(circlePath(center: mbus, radius: busCoreR))"
      android:fillColor="#FFFFFFFF" />
  </vector>
  """
}

/// Monochrome vector matching iOS `icon-tinted.png` for Android 13+ themed launcher icons.
/// Uses single-color `#FFFFFF` strokes/fills with hollow stop and bus centers so the launcher
/// tint palette cleanly shows through.
func generateMonochromeXML() -> String {
  let mp0 = mapPt(p0)
  let mc11 = mapPt(seg1.c1)
  let mc12 = mapPt(seg1.c2)
  let me1 = mapPt(seg1.end)
  let mc21 = mapPt(seg2.c1)
  let mc22 = mapPt(seg2.c2)
  let me2 = mapPt(seg2.end)
  let mbus = mapPt(busPt)

  // Split route segments slightly back from stop & bus centers so hollow interiors remain transparent.
  let routeW = fmt(68.0 * safeScale)
  let stopOuterR: CGFloat = 57.0 * safeScale
  let stopInnerR: CGFloat = 35.0 * safeScale
  let pulseOuterR: CGFloat = 215.0 * safeScale
  let pulseInnerR: CGFloat = 150.0 * safeScale
  let pulseW = fmt(14.0 * safeScale)
  let busOuterR: CGFloat = 92.0 * safeScale
  let busInnerR: CGFloat = 42.0 * safeScale

  // Clip the route stroke out of the 3 hollow stop holes and the hollow bus core using clip-path
  // (outer bounding rect + evenOdd holes).
  let holesD = "M0,0h108v108h-108z "
    + "\(circlePath(center: mp0, radius: stopInnerR)) "
    + "\(circlePath(center: me1, radius: stopInnerR)) "
    + "\(circlePath(center: me2, radius: stopInnerR)) "
    + "\(circlePath(center: mbus, radius: busInnerR))"

  let routeD = "M\(fmt(mp0.x)),\(fmt(mp0.y))"
    + "C\(fmt(mc11.x)),\(fmt(mc11.y)) \(fmt(mc12.x)),\(fmt(mc12.y)) \(fmt(me1.x)),\(fmt(me1.y))"
    + "C\(fmt(mc21.x)),\(fmt(mc21.y)) \(fmt(mc22.x)),\(fmt(mc22.y)) \(fmt(me2.x)),\(fmt(me2.y))"

  var stopRings = ""
  for stop in [mp0, me1, me2] {
    stopRings += """
      <path
        android:pathData="\(ringPath(center: stop, outerRadius: stopOuterR, innerRadius: stopInnerR))"
        android:fillColor="#FFFFFFFF"
        android:fillType="evenOdd" />

    """
  }

  return """
  <?xml version="1.0" encoding="utf-8"?>
  <vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Pulse rings -->
    <path
      android:pathData="\(circlePath(center: mbus, radius: pulseOuterR))"
      android:strokeColor="#38FFFFFF"
      android:strokeWidth="\(pulseW)" />
    <path
      android:pathData="\(circlePath(center: mbus, radius: pulseInnerR))"
      android:strokeColor="#66FFFFFF"
      android:strokeWidth="\(pulseW)" />

    <!-- Route line clipped outside hollow stop and bus centers -->
    <group>
      <clip-path android:pathData="\(holesD)" />
      <path
        android:pathData="\(routeD)"
        android:strokeColor="#FFFFFFFF"
        android:strokeWidth="\(routeW)"
        android:strokeLineCap="round"
        android:strokeLineJoin="round" />
    </group>

    <!-- Hollow stop rings -->
  \(stopRings)  <!-- Hollow live bus ring -->
    <path
      android:pathData="\(ringPath(center: mbus, outerRadius: busOuterR, innerRadius: busInnerR))"
      android:fillColor="#FFFFFFFF"
      android:fillType="evenOdd" />
  </vector>
  """
}

func generateAdaptiveIconXML() -> String {
  """
  <?xml version="1.0" encoding="utf-8"?>
  <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
  </adaptive-icon>
  """
}

func renderLegacyPNG(pixels: Int, circular: Bool) -> CGImage {
  let space = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: pixels,
    height: pixels,
    bitsPerComponent: 8,
    bytesPerRow: 0,
    space: space,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!
  ctx.interpolationQuality = .high
  ctx.setShouldAntialias(true)

  // Top-left origin, scaled to canonical 1024x1024 space
  ctx.translateBy(x: 0, y: CGFloat(pixels))
  ctx.scaleBy(x: CGFloat(pixels) / baseSize, y: -CGFloat(pixels) / baseSize)
  ctx.setLineCap(.round)
  ctx.setLineJoin(.round)

  let clipRect = CGRect(x: 0, y: 0, width: baseSize, height: baseSize)
  if circular {
    ctx.addEllipse(in: clipRect)
    ctx.clip()
  } else {
    let cornerRadius: CGFloat = baseSize * 0.18
    let rounded = CGPath(roundedRect: clipRect, cornerWidth: cornerRadius, cornerHeight: cornerRadius, transform: nil)
    ctx.addPath(rounded)
    ctx.clip()
  }

  // Background linear gradient (matches iOS light variant)
  let gradient = CGGradient(
    colorsSpace: space,
    colors: [rgb(0x2F80ED), rgb(0x0B2E83)] as CFArray,
    locations: [0, 1]
  )!
  ctx.drawLinearGradient(gradient, start: CGPoint(x: 0, y: 0), end: CGPoint(x: baseSize, y: baseSize), options: [])

  // For circular mask, inset artwork slightly so stops never kiss the circle edge
  if circular {
    let insetScale: CGFloat = 0.88
    let delta = baseSize * (1.0 - insetScale) / 2.0
    ctx.translateBy(x: delta, y: delta)
    ctx.scaleBy(x: insetScale, y: insetScale)
  }

  let path = CGMutablePath()
  path.move(to: p0)
  path.addCurve(to: seg1.end, control1: seg1.c1, control2: seg1.c2)
  path.addCurve(to: seg2.end, control1: seg2.c1, control2: seg2.c2)

  // Route casing + white path
  ctx.addPath(path)
  ctx.setStrokeColor(rgb(0x061B52, 0.35))
  ctx.setLineWidth(96)
  ctx.strokePath()

  ctx.addPath(path)
  ctx.setStrokeColor(rgb(0xFFFFFF))
  ctx.setLineWidth(68)
  ctx.strokePath()

  // Stops
  for point in [p0, seg1.end, seg2.end] {
    ctx.setFillColor(rgb(0xFFFFFF))
    ctx.fillEllipse(in: CGRect(x: point.x - 46, y: point.y - 46, width: 92, height: 92))
    ctx.setStrokeColor(rgb(0x0B2E83))
    ctx.setLineWidth(22)
    ctx.strokeEllipse(in: CGRect(x: point.x - 46, y: point.y - 46, width: 92, height: 92))
  }

  // Pulse rings
  for (radius, alpha) in [(215.0, 0.16), (150.0, 0.30)] as [(CGFloat, CGFloat)] {
    ctx.setStrokeColor(rgb(0xFFFFFF, alpha))
    ctx.setLineWidth(14)
    ctx.strokeEllipse(in: CGRect(x: busPt.x - radius, y: busPt.y - radius, width: radius * 2, height: radius * 2))
  }

  // Bus shadow + amber disc + white core
  ctx.setShadow(offset: CGSize(width: 0, height: 10), blur: 30, color: rgb(0x000000, 0.35))
  ctx.setFillColor(rgb(0xFFB020))
  ctx.fillEllipse(in: CGRect(x: busPt.x - 92, y: busPt.y - 92, width: 184, height: 184))
  ctx.setShadow(offset: .zero, blur: 0, color: nil)
  ctx.setFillColor(rgb(0xFFFFFF))
  ctx.fillEllipse(in: CGRect(x: busPt.x - 42, y: busPt.y - 42, width: 84, height: 84))

  return ctx.makeImage()!
}

func writePNG(_ image: CGImage, to url: URL) {
  let destination = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
  CGImageDestinationAddImage(destination, image, nil)
  guard CGImageDestinationFinalize(destination) else { fatalError("could not write \(url.path)") }
}

func writeUTF8(_ content: String, to url: URL) throws {
  try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
  try (content + "\n").write(to: url, atomically: true, encoding: .utf8)
}

let resArg = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "app/src/main/res"
let resDir = URL(fileURLWithPath: resArg, isDirectory: true)

// 1. Adaptive icon vector drawables
try writeUTF8(generateBackgroundXML(), to: resDir.appendingPathComponent("drawable/ic_launcher_background.xml"))
try writeUTF8(generateForegroundXML(), to: resDir.appendingPathComponent("drawable/ic_launcher_foreground.xml"))
try writeUTF8(generateMonochromeXML(), to: resDir.appendingPathComponent("drawable/ic_launcher_monochrome.xml"))

// 2. Adaptive icon descriptors (API 26+)
let adaptiveXML = generateAdaptiveIconXML()
try writeUTF8(adaptiveXML, to: resDir.appendingPathComponent("mipmap-anydpi-v26/ic_launcher.xml"))
try writeUTF8(adaptiveXML, to: resDir.appendingPathComponent("mipmap-anydpi-v26/ic_launcher_round.xml"))

// 3. Legacy raster fallbacks across all standard Android densities
let densities: [(String, Int)] = [
  ("mdpi", 48),
  ("hdpi", 72),
  ("xhdpi", 96),
  ("xxhdpi", 144),
  ("xxxhdpi", 192),
]

for (bucket, px) in densities {
  let dir = resDir.appendingPathComponent("mipmap-\(bucket)", isDirectory: true)
  try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
  writePNG(renderLegacyPNG(pixels: px, circular: false), to: dir.appendingPathComponent("ic_launcher.png"))
  writePNG(renderLegacyPNG(pixels: px, circular: true), to: dir.appendingPathComponent("ic_launcher_round.png"))
}

print("Generated Android adaptive vectors and \(densities.count * 2) legacy mipmap PNGs in \(resDir.path)")
