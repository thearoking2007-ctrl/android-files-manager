package android.net;

import java.io.File;

public class Uri {
    public static final Uri EMPTY = new Uri("");

    private final String uriString;

    public Uri() {
        this.uriString = "";
    }

    public Uri(String uriString) {
        this.uriString = uriString != null ? uriString : "";
    }

    public static Uri parse(String uriString) {
        if (uriString == null) return EMPTY;
        return new Uri(uriString);
    }

    public static Uri fromFile(File file) {
        if (file == null) return EMPTY;
        return new Uri(file.toURI().toString());
    }

    public String getScheme() {
        int idx = uriString.indexOf(":");
        return idx != -1 ? uriString.substring(0, idx) : null;
    }

    @Override
    public String toString() {
        return uriString;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        Uri uri = (Uri) obj;
        return uriString.equals(uri.uriString);
    }

    @Override
    public int hashCode() {
        return uriString.hashCode();
    }
}
