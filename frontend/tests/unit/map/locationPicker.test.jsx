import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent } from "@testing-library/react";

// Ortak haritadan konum seçici (okul V23, öğrenci evi V24 / Sprint 7). Leaflet jsdom'da çizilmez:
// RouteMap sahte bileşenle değiştirilir ve aldığı props kaydedilir.

let mapProps = null;
vi.mock("@/components/map/RouteMap", () => ({
  default: (props) => {
    mapProps = props;
    const { school, stops = [], onMapClick, onStopDrag, onSchoolDrag } = props;
    return (
      <div data-testid="route-map">
        {school && <span data-testid="school-pin">{`${school.name}@${school.lat},${school.lng}`}</span>}
        {stops.map((s) => (
          <span key={s.id} data-testid="home-pin">{`${s.seq}|${s.title}@${s.lat},${s.lng}`}</span>
        ))}
        <button type="button" onClick={() => onMapClick?.(38.4621, 27.2153)}>
          haritaya tıkla
        </button>
        {onStopDrag && (
          <button type="button" onClick={() => onStopDrag(stops[0]?.id, 38.5, 27.3)}>
            ev iğnesini sürükle
          </button>
        )}
        {onSchoolDrag && (
          <button type="button" onClick={() => onSchoolDrag(38.6, 27.4)}>
            okul iğnesini sürükle
          </button>
        )}
      </div>
    );
  },
}));

import LocationPicker from "@/components/map/LocationPicker";

beforeEach(() => {
  mapProps = null;
});

describe("LocationPicker — okul iğnesi (varsayılan)", () => {
  it("konum varsa okul işareti adıyla haritaya verilir; tıklama ve sürükleme onChange'e gider", async () => {
    const onChange = vi.fn();
    render(<LocationPicker label="Okulun konumu" latitude={38.4} longitude={27.1} pinName="Ege Koleji" onChange={onChange} />);

    expect(await screen.findByTestId("school-pin")).toHaveTextContent("Ege Koleji@38.4,27.1");
    expect(screen.queryByTestId("home-pin")).not.toBeInTheDocument();
    expect(mapProps.stops).toBeUndefined();
    expect(mapProps.height).toBe(280);

    fireEvent.click(screen.getByText("haritaya tıkla"));
    expect(onChange).toHaveBeenLastCalledWith(38.4621, 27.2153);
    fireEvent.click(screen.getByText("okul iğnesini sürükle"));
    expect(onChange).toHaveBeenLastCalledWith(38.6, 27.4);
  });

  it("pinName yoksa 'Okul'; konum yoksa işaret yok ve boş metin görünür", async () => {
    const { rerender } = render(<LocationPicker latitude={38.4} longitude={27.1} onChange={vi.fn()} />);
    expect(await screen.findByTestId("school-pin")).toHaveTextContent("Okul@38.4,27.1");

    rerender(<LocationPicker latitude={null} longitude={null} onChange={vi.fn()} />);
    expect(screen.queryByTestId("school-pin")).not.toBeInTheDocument();
    expect(screen.getByText("Konum işaretlenmedi — haritada yerine tıklayın.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Konumu temizle/ })).not.toBeInTheDocument();
  });
});

describe("LocationPicker — ev iğnesi", () => {
  it("ev 'Ev' yazılı sürüklenebilir durak olarak, okul referans işareti olarak verilir", async () => {
    const onChange = vi.fn();
    render(
      <LocationPicker
        pin="home"
        pinName="Ada — ev"
        label="Evin konumu"
        latitude={38.45}
        longitude={27.2}
        reference={{ lat: 38.46, lng: 27.21, name: "Ege Koleji" }}
        onChange={onChange}
      />
    );

    expect(await screen.findByTestId("home-pin")).toHaveTextContent("Ev|Ada — ev@38.45,27.2");
    expect(mapProps.stops).toEqual([{ id: "home", lat: 38.45, lng: 27.2, seq: "Ev", title: "Ada — ev", highlight: true }]);
    expect(screen.getByTestId("school-pin")).toHaveTextContent("Ege Koleji@38.46,27.21");
    expect(mapProps.onSchoolDrag).toBeUndefined(); // okul referansı sürüklenmez

    fireEvent.click(screen.getByText("ev iğnesini sürükle"));
    expect(onChange).toHaveBeenLastCalledWith(38.5, 27.3);
    fireEvent.click(screen.getByText("haritaya tıkla"));
    expect(onChange).toHaveBeenLastCalledWith(38.4621, 27.2153);
  });

  it("konumsuz ev: iğne yok; eksik koordinatlı referans gösterilmez; pinName yoksa 'Ev'", async () => {
    const { rerender } = render(
      <LocationPicker pin="home" latitude={null} longitude={null} reference={{ lat: 38.46, lng: null, name: "X" }} onChange={vi.fn()} />
    );
    await screen.findByTestId("route-map");
    expect(screen.queryByTestId("home-pin")).not.toBeInTheDocument();
    expect(screen.queryByTestId("school-pin")).not.toBeInTheDocument();
    expect(mapProps.stops).toEqual([]);
    expect(mapProps.school).toBeNull();

    rerender(<LocationPicker pin="home" latitude={38.45} longitude={27.2} onChange={vi.fn()} />);
    expect(screen.getByTestId("home-pin")).toHaveTextContent("Ev|Ev@38.45,27.2");
  });
});

describe("LocationPicker — ortak", () => {
  it("koordinatları gösterir; 'Konumu temizle' onChange(null, null) çağırır", async () => {
    const onChange = vi.fn();
    render(<LocationPicker pin="home" latitude={38.451234} longitude={27.201234} onChange={onChange} />);
    await screen.findByTestId("route-map");
    expect(screen.getByText("38.451234")).toBeInTheDocument();
    expect(screen.getByText("27.201234")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: /Konumu temizle/ }));
    expect(onChange).toHaveBeenCalledWith(null, null);
  });

  it("yalnız biri doluysa konumsuz sayılır (temizle düğmesi yok)", async () => {
    render(<LocationPicker latitude={38.4} longitude={null} emptyText="Konum yok." onChange={vi.fn()} />);
    await screen.findByTestId("route-map");
    expect(screen.getByText("Konum yok.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Konumu temizle/ })).not.toBeInTheDocument();
  });

  it("başlık grubu etiketler; hata varken yardım gizlenir", async () => {
    const { rerender } = render(<LocationPicker label="Evin konumu" labelId="lbl" help="Yardım metni" onChange={vi.fn()} />);
    await screen.findByTestId("route-map");
    expect(screen.getByRole("group", { name: "Evin konumu" })).toBeInTheDocument();
    expect(screen.getByText("Yardım metni")).toBeInTheDocument();
    expect(mapProps.ariaLabel).toBe("Evin konumu");

    rerender(<LocationPicker label="Evin konumu" labelId="lbl" help="Yardım metni" error="Enlem geçersiz." ariaLabel="Harita" onChange={vi.fn()} />);
    expect(screen.getByRole("alert")).toHaveTextContent("Enlem geçersiz.");
    expect(screen.queryByText("Yardım metni")).not.toBeInTheDocument();
    expect(mapProps.ariaLabel).toBe("Harita");
  });
});
