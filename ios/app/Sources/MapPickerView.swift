import SwiftUI
import MapKit

struct MapPickerView: View {
    @Environment(\.dismiss) private var dismiss
    var onSave: (PlaygroundSpot) -> Void

    @State private var region = MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 41.651258, longitude: 123.413925),
        span: MKCoordinateSpan(latitudeDelta: 0.004, longitudeDelta: 0.004)
    )
    @State private var name: String = ""
    @State private var heading: Double = 0.0
    @State private var straight: Double = 85.00
    @State private var radius: Double = 41.00
    @State private var presetCenter: CLLocationCoordinate2D? = nil

    var body: some View {
        NavigationView {
            ZStack {
                Map(coordinateRegion: $region)
                    .ignoresSafeArea(edges: .bottom)
                    .onChange(of: region.center.latitude) { _ in clearPresetNameIfMoved() }
                    .onChange(of: region.center.longitude) { _ in clearPresetNameIfMoved() }

                // 中心跑道轮廓参考 + 十字准星（随朝向实时旋转）
                VStack(spacing: 8) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 42)
                            .stroke(TrackClay.primary, lineWidth: 3)
                            .background(RoundedRectangle(cornerRadius: 42).fill(TrackClay.primary.opacity(0.14)))
                            .frame(width: 84, height: 156)
                            .rotationEffect(.degrees(heading))
                        Image(systemName: "plus")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundColor(TrackClay.ink)
                            .shadow(color: .white, radius: 3)
                    }
                    Text("拖动地图将跑道轮廓对准操场")
                        .font(.caption.bold())
                        .padding(.horizontal, 12)
                        .padding(.vertical, 5)
                        .background(TrackClay.surface.opacity(0.95))
                        .foregroundColor(TrackClay.ink)
                        .cornerRadius(999)
                        .overlay(Capsule().stroke(TrackClay.border, lineWidth: 1))
                        .shadow(color: Color.black.opacity(0.10), radius: 6, y: 2)
                }
                .allowsHitTesting(false)

                VStack {
                    Spacer()
                    VStack(spacing: 10) {
                        HStack(spacing: 8) {
                            quickJump("浑南田径场", lat: 41.651258, lng: 123.413925, hd: 0.2, st: 85.00, rd: 41.00)
                            quickJump("五五", lat: 41.762906, lng: 123.407957, hd: 3.6, st: 86.00, rd: 40.50)
                            quickJump("五四", lat: 41.765288, lng: 123.417234, hd: 3.7, st: 87.50, rd: 40.80)
                        }

                        TextField("操场名称（留空自动命名）", text: $name)
                            .padding(10)
                            .background(TrackClay.input)
                            .foregroundColor(TrackClay.ink)
                            .cornerRadius(10)
                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(TrackClay.border, lineWidth: 1))

                        HStack {
                            Text("朝向 \(Int(heading))°")
                                .font(.caption.bold())
                                .foregroundColor(TrackClay.sub)
                                .frame(width: 68, alignment: .leading)
                            Slider(value: $heading, in: 0...360, step: 1)
                                .tint(TrackClay.primary)
                        }

                        Button(action: saveSpot) {
                            Text("保存此操场")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(TrackClay.primary)
                                .foregroundColor(.white)
                                .cornerRadius(12)
                        }
                    }
                    .padding(14)
                    .background(TrackClay.surface.opacity(0.97))
                    .cornerRadius(18)
                    .overlay(RoundedRectangle(cornerRadius: 18).stroke(TrackClay.div, lineWidth: 1))
                    .shadow(color: Color.black.opacity(0.12), radius: 16, y: 4)
                    .padding(.horizontal, 12)
                    .padding(.bottom, 12)
                }
            }
            .navigationTitle("地图选点")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                        .foregroundColor(TrackClay.sub)
                }
            }
        }
    }

    private func clearPresetNameIfMoved() {
        guard let pc = presetCenter else { return }
        if abs(region.center.latitude - pc.latitude) > 0.0005 || abs(region.center.longitude - pc.longitude) > 0.0005 {
            name = ""
            presetCenter = nil
        }
    }

    private func quickJump(_ label: String, lat: Double, lng: Double, hd: Double, st: Double, rd: Double) -> some View {
        let active = (name == label)
        return Button(action: {
            let center = CLLocationCoordinate2D(latitude: lat, longitude: lng)
            region.center = center
            presetCenter = center
            name = label
            heading = hd
            straight = st
            radius = rd
        }) {
            Text(label)
                .font(.caption.bold())
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(active ? TrackClay.primaryTint : TrackClay.input)
                .foregroundColor(active ? TrackClay.primaryDeep : TrackClay.ink)
                .cornerRadius(9)
                .overlay(RoundedRectangle(cornerRadius: 9).stroke(active ? TrackClay.primaryBorder : Color.clear, lineWidth: 1))
        }
    }

    private func saveSpot() {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let perim = Int((2.0 * straight + 2.0 * .pi * radius).rounded())
        let spot = PlaygroundSpot(
            name: trimmed.isEmpty ? "自定义操场 \(perim)m" : trimmed,
            lat: region.center.latitude,
            lng: region.center.longitude,
            heading: heading,
            straight: straight,
            radius: radius
        )
        onSave(spot)
        dismiss()
    }
}
