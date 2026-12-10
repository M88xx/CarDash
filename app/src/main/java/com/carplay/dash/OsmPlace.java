package com.carplay.dash;

/** نتيجة مكان من OpenStreetMap/Nominatim/Overpass. */
final class OsmPlace {
    String id = "";
    String name = "";
    String address = "";
    String category = "";
    String subtype = "";
    double latitude;
    double longitude;
    float distanceMeters = -1f;
    boolean selected;

    String getTitle() {
        if (name != null && name.length() > 0) return name;
        return getKindLabel();
    }

    String getKindLabel() {
        String value = (subtype != null && subtype.length() > 0) ? subtype : category;
        if (value == null) return "مكان";
        if ("restaurant".equals(value) || "fast_food".equals(value) || "food_court".equals(value)) {
            return "مطعم";
        }
        if ("cafe".equals(value)) return "مقهى";
        if ("fuel".equals(value)) return "محطة وقود";
        if ("pharmacy".equals(value)) return "صيدلية";
        if ("hospital".equals(value)) return "مستشفى";
        if ("clinic".equals(value) || "doctors".equals(value) || "dentist".equals(value)) {
            return "رعاية صحية";
        }
        if ("bank".equals(value)) return "بنك";
        if ("mall".equals(value)) return "مركز تجاري";
        if ("supermarket".equals(value)) return "سوبرماركت";
        if ("convenience".equals(value)) return "متجر";
        if ("hotel".equals(value)) return "فندق";
        if ("museum".equals(value) || "attraction".equals(value)) return "معلم";
        if ("place_of_worship".equals(value)) return "مكان عبادة";
        if ("school".equals(value) || "college".equals(value) || "university".equals(value)) {
            return "تعليم";
        }
        if ("bus_station".equals(value) || "bus_stop".equals(value)) return "نقل عام";
        if (value.length() > 0) {
            return value.replace('_', ' ');
        }
        return "مكان";
    }

    int getMarkerColor() {
        String value = (subtype != null && subtype.length() > 0) ? subtype : category;
        if ("restaurant".equals(value) || "fast_food".equals(value) || "food_court".equals(value)) {
            return 0xFFF59E0B;
        }
        if ("cafe".equals(value)) return 0xFFC08457;
        if ("fuel".equals(value)) return 0xFFEF4444;
        if ("pharmacy".equals(value) || "hospital".equals(value) || "clinic".equals(value)
                || "doctors".equals(value) || "dentist".equals(value)) {
            return 0xFF22C55E;
        }
        if ("shop".equals(category) || "mall".equals(value) || "supermarket".equals(value)) {
            return 0xFFA855F7;
        }
        if ("tourism".equals(category) || "historic".equals(category)) return 0xFF14B8A6;
        return 0xFF0A84FF;
    }

    String getSubtitle() {
        StringBuilder subtitle = new StringBuilder(getKindLabel());
        if (distanceMeters >= 0f) {
            subtitle.append(" • ");
            if (distanceMeters >= 1000f) {
                subtitle.append(String.format(java.util.Locale.US, "%.1f كم",
                        distanceMeters / 1000f));
            } else {
                subtitle.append(Math.round(distanceMeters)).append(" م");
            }
        }
        if (address != null && address.length() > 0) {
            subtitle.append("\n").append(address);
        }
        return subtitle.toString();
    }
}
