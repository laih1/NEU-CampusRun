import SwiftUI
import MapKit

struct MapPickerView: View {
    @Environment(\.dismiss) private var dismiss
    var onSave: (PlaygroundSpot) -> Void

    @State private var region = MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 41.651436, longitude: 123.413828),
        span: MKCoordinateSpan(latitudeDelta: 0.004, longitudeDelta: 0.004)
    )
    @State private var name: String = "浑南田径场"
    @State private var heading: Double = 3.0
    @State private var straight: Double = 84.39
    @State private var radius: Double = 36.80

    var body: some View {
        NavigationView {
            ZStack {
                Map(coordinateRegion: $region)
                    .ignoresSafeArea(edges: .bottom)

                // 中心十字准星与操场朝向预览
                VStack(spacing: 4) {
                    Image(systemName: "plus")
                        .font(.system(size: 24, weight: .bold))
                        .foregroundColor(Color(hex: 0xFE4A49))
                        .shadow(color: .white, radius: 3)
                    Text("拖动地图将十字对准操场中心")
                        .font(.caption.bold())
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.94))
                        .foregroundColor(Color(hex: 0x1F242D))
                        .cornerRadius(999)
                        .shadow(color: Color.black.opacity(0.14), radius: 6, y: 2)
                }
                .allowsHitTesting(false)

                VStack {
                    Spacer()
                    VStack(spacing: 10) {
                        HStack(spacing: 8) {
                            quickJump("浑南田径场", lat: 41.651436, lng: 123.413828, st: 84.39, rd: 36.80)
                            quickJump("五五", lat: 41.762865, lng: 123.408033, st: 88.70, rd: 43.56)
                            quickJump("五四", lat: 41.765308, lng: 123.417269, st: 88.70, rd: 43.56)
                        }

                        TextField("操场名称", text: $name)
                            .padding(10)
                            .background(Color(hex: 0xF5F7FA))
                            .foregroundColor(Color(hex: 0x1F242D))
                            .cornerRadius(10)
                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(Color(hex: 0xE6EAEF), lineWidth: 1))

                        HStack {
                            Text("朝向 \(Int(heading))°")
                                .font(.caption.bold())
                                .foregroundColor(Color(hex: 0x7A8494))
                                .frame(width: 68, alignment: .leading)
                            Slider(value: $heading, in: 0...180, step: 1)
                                .accentColor(Color(hex: 0xEDBA37))
                        }

                        Button(action: saveSpot) {
                            Text("保存此操场")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color(hex: 0xEDBA37))
                                .foregroundColor(.white)
                                .cornerRadius(12)
                        }
                    }
                    .padding(14)
                    .background(Color.white.opacity(0.97))
                    .cornerRadius(18)
                    .shadow(color: Color.black.opacity(0.14), radius: 16, y: 4)
                    .padding(.horizontal, 12)
                    .padding(.bottom, 12)
                }
            }
            .navigationTitle("地图选点")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
            }
        }
    }

    private func quickJump(_ label: String, lat: Double, lng: Double, st: Double, rd: Double) -> some View {
        Button(action: {
            region.center = CLLocationCoordinate2D(latitude: lat, longitude: lng)
            name = label
            heading = 3.0
            straight = st
            radius = rd
        }) {
            Text(label)
                .font(.caption.bold())
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(Color(hex: 0xF2F5F8))
                .foregroundColor(Color(hex: 0x1F242D))
                .cornerRadius(8)
        }
    }

    private func saveSpot() {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let spot = PlaygroundSpot(
            name: trimmed.isEmpty ? "默认操场 400m" : trimmed,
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
