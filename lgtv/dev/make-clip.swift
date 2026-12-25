import AVFoundation
import AppKit
let out = URL(fileURLWithPath: CommandLine.arguments[1]); let secs = Int(CommandLine.arguments[2])!
try? FileManager.default.removeItem(at: out)
let W = 1280, H = 720, fps = 25
let w = try! AVAssetWriter(outputURL: out, fileType: .mp4)
w.shouldOptimizeForNetworkUse = true
let v = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: W, AVVideoHeightKey: H,
  AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 1_200_000, AVVideoMaxKeyFrameIntervalKey: 50]])
let ad = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: v, sourcePixelBufferAttributes: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA, kCVPixelBufferWidthKey as String: W, kCVPixelBufferHeightKey as String: H])
let a = AVAssetWriterInput(mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 48000, AVNumberOfChannelsKey: 2, AVEncoderBitRateKey: 96000])
w.add(v); w.add(a); w.startWriting(); w.startSession(atSourceTime: .zero)
let g = DispatchGroup()
var f = 0; g.enter()
v.requestMediaDataWhenReady(on: DispatchQueue(label: "v")) {
  while v.isReadyForMoreMediaData {
    if f >= secs * fps { v.markAsFinished(); g.leave(); return }
    var pb: CVPixelBuffer?; CVPixelBufferPoolCreatePixelBuffer(nil, ad.pixelBufferPool!, &pb); let b = pb!
    CVPixelBufferLockBaseAddress(b, [])
    let c = CGContext(data: CVPixelBufferGetBaseAddress(b), width: W, height: H, bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(b), space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)!
    let hue = CGFloat(f % (fps * 60)) / CGFloat(fps * 60)
    c.setFillColor(NSColor(hue: hue, saturation: 0.6, brightness: 0.45, alpha: 1).cgColor); c.fill(CGRect(x: 0, y: 0, width: W, height: H))
    c.setFillColor(NSColor.white.cgColor); c.fill(CGRect(x: (f * 6) % W, y: 90, width: 60, height: 60))
    NSGraphicsContext.current = NSGraphicsContext(cgContext: c, flipped: false)
    let s = String(format: "TEST %02d:%02d.%02d", f / fps / 60, f / fps % 60, f % fps)
    (s as NSString).draw(at: NSPoint(x: 260, y: 300), withAttributes: [.font: NSFont.monospacedDigitSystemFont(ofSize: 110, weight: .bold), .foregroundColor: NSColor.white])
    CVPixelBufferUnlockBaseAddress(b, [])
    ad.append(b, withPresentationTime: CMTime(value: CMTimeValue(f), timescale: CMTimeScale(fps))); f += 1
  }
}
var fmt: CMAudioFormatDescription?
var d = AudioStreamBasicDescription(mSampleRate: 48000, mFormatID: kAudioFormatLinearPCM, mFormatFlags: kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked, mBytesPerPacket: 4, mFramesPerPacket: 1, mBytesPerFrame: 4, mChannelsPerFrame: 2, mBitsPerChannel: 16, mReserved: 0)
CMAudioFormatDescriptionCreate(allocator: nil, asbd: &d, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &fmt)
var n = 0; let N = 4800; g.enter()
a.requestMediaDataWhenReady(on: DispatchQueue(label: "a")) {
  while a.isReadyForMoreMediaData {
    if n >= secs * 48000 { a.markAsFinished(); g.leave(); return }
    var pcm = [Int16](repeating: 0, count: N * 2)
    for i in 0..<N { let t = Double(n + i) / 48000; let on = t.truncatingRemainder(dividingBy: 1) < 0.1; let s = on ? Int16(sin(t * 2 * .pi * 660) * 4000) : 0; pcm[i*2] = s; pcm[i*2+1] = s }
    var bb: CMBlockBuffer?; CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: N * 4, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: N * 4, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &bb)
    CMBlockBufferReplaceDataBytes(with: pcm, blockBuffer: bb!, offsetIntoDestination: 0, dataLength: N * 4)
    var sb: CMSampleBuffer?; CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: bb!, formatDescription: fmt!, sampleCount: N, presentationTimeStamp: CMTime(value: CMTimeValue(n), timescale: 48000), packetDescriptions: nil, sampleBufferOut: &sb)
    a.append(sb!); n += N
  }
}
g.wait(); let sem = DispatchSemaphore(value: 0); w.finishWriting { sem.signal() }; sem.wait()
print(w.status == .completed ? "ok" : "failed \(String(describing: w.error))")
