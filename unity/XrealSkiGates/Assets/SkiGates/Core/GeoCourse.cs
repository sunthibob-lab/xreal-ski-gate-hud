using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Xml;

namespace SkiGates.Core
{
    /// <summary>WGS84 position in degrees. Mirrors com.skigatehud.core.geo (Android app).</summary>
    public readonly struct GeoPoint
    {
        public readonly double Lat, Lon;
        /// <summary>Altitude in metres (GPX &lt;ele&gt;; the Android app writes lidar ground elevation), or NaN if unknown.</summary>
        public readonly double Alt;
        public GeoPoint(double lat, double lon) : this(lat, lon, double.NaN) { }
        public GeoPoint(double lat, double lon, double alt)
        {
            if (lat < -90 || lat > 90) throw new ArgumentOutOfRangeException(nameof(lat));
            if (lon < -180 || lon > 180) throw new ArgumentOutOfRangeException(nameof(lon));
            Lat = lat; Lon = lon; Alt = alt;
        }
        public bool HasAlt => !double.IsNaN(Alt);
    }

    public static class Geo
    {
        public const double EarthRadiusM = 6371008.8;
        static double Rad(double d) => d * Math.PI / 180.0;

        public static double DistanceM(GeoPoint a, GeoPoint b)
        {
            double dLat = Rad(b.Lat - a.Lat), dLon = Rad(b.Lon - a.Lon);
            double h = Math.Pow(Math.Sin(dLat / 2), 2) + Math.Cos(Rad(a.Lat)) * Math.Cos(Rad(b.Lat)) * Math.Pow(Math.Sin(dLon / 2), 2);
            return 2 * EarthRadiusM * Math.Asin(Math.Sqrt(Math.Min(1, Math.Max(0, h))));
        }

        /// <summary>Initial bearing a→b, degrees clockwise from true north (0..360).</summary>
        public static double BearingDeg(GeoPoint a, GeoPoint b)
        {
            double p1 = Rad(a.Lat), p2 = Rad(b.Lat), dl = Rad(b.Lon - a.Lon);
            double y = Math.Sin(dl) * Math.Cos(p2);
            double x = Math.Cos(p1) * Math.Sin(p2) - Math.Sin(p1) * Math.Cos(p2) * Math.Cos(dl);
            return (Math.Atan2(y, x) * 180.0 / Math.PI + 360.0) % 360.0;
        }
    }

    /// <summary>Flat-earth projection around an origin (east, north metres). Same sphere as <see cref="Geo"/>.</summary>
    public sealed class LocalProjection
    {
        public readonly GeoPoint Origin;
        readonly double _mLat, _mLon;

        public LocalProjection(GeoPoint origin)
        {
            Origin = origin;
            _mLat = Geo.EarthRadiusM * Math.PI / 180.0;
            _mLon = _mLat * Math.Cos(origin.Lat * Math.PI / 180.0);
        }

        public void ToLocal(GeoPoint p, out double east, out double north)
        {
            east = (p.Lon - Origin.Lon) * _mLon;
            north = (p.Lat - Origin.Lat) * _mLat;
        }
    }

    /// <summary>Where a gate's coordinates came from (same values as the Android app's GateSource).</summary>
    public enum GateSource { Planned, Surveyed, MapEstimate }

    public sealed class GeoGate
    {
        public readonly GeoPoint Point;
        public readonly GateColor Color;
        public readonly double WidthM;
        public readonly GateSource Source;
        /// <summary>Survey uncertainty in metres (GPS), or NaN when not surveyed.</summary>
        public readonly double UncertaintyM;
        public GeoGate(GeoPoint point, GateColor color, double widthM, GateSource source = GateSource.Planned, double uncertaintyM = double.NaN)
        { Point = point; Color = color; WidthM = widthM; Source = source; UncertaintyM = uncertaintyM; }

        /// <summary>Same rule as the Android app: surveyed and ±5 m or better.</summary>
        public bool Verified => Source == GateSource.Surveyed && !double.IsNaN(UncertaintyM) && UncertaintyM <= 5.0;
    }

    /// <summary>
    /// A gate course by geographic coordinates, as exported from the Android app
    /// (GPX waypoints with type RED/BLUE). Colours always alternate.
    /// </summary>
    public sealed class GeoCourse
    {
        public readonly string Name;
        public readonly IReadOnlyList<GeoGate> Gates;
        /// <summary>Start and finish points from the Android export (metadata extensions), or null.</summary>
        public readonly GeoPoint? Start, Finish;

        public GeoCourse(string name, IReadOnlyList<GeoGate> gates, GeoPoint? start = null, GeoPoint? finish = null)
        {
            Name = name; Start = start; Finish = finish;
            var list = new List<GeoGate>(gates.Count);
            for (int i = 0; i < gates.Count; i++)
                list.Add(new GeoGate(gates[i].Point, i % 2 == 0 ? GateColor.Red : GateColor.Blue, gates[i].WidthM, gates[i].Source, gates[i].UncertaintyM));
            Gates = list;
        }

        /// <summary>Course direction at gate i (degrees from north); see the Android GeoCourse.directionDeg.</summary>
        public double DirectionDeg(int i)
        {
            int n = Gates.Count;
            if (n < 2) return 0;
            if (n == 2) return Geo.BearingDeg(Gates[0].Point, Gates[1].Point);
            int a = Math.Max(0, Math.Min(i - 1, n - 3));
            return Geo.BearingDeg(Gates[a].Point, Gates[a + 2].Point);
        }

        /// <summary>
        /// ESTIMATED ground altitude at a local point (east, north), by inverse-distance
        /// weighting of the gate / start / finish altitudes in the file (lidar ground
        /// heights written by the Android app). NaN when the file carries no altitudes.
        /// This is an interpolation between course points, not a terrain model.
        /// </summary>
        public double EstimateGroundAlt(LocalProjection proj, double east, double north)
        {
            double wSum = 0, aSum = 0;
            void Add(GeoPoint p)
            {
                if (!p.HasAlt) return;
                proj.ToLocal(p, out double e, out double n);
                double d2 = (e - east) * (e - east) + (n - north) * (n - north);
                if (d2 < 0.01) d2 = 0.01;
                double w = 1.0 / d2; wSum += w; aSum += w * p.Alt;
            }
            foreach (var g in Gates) Add(g.Point);
            if (Start.HasValue) Add(Start.Value);
            if (Finish.HasValue) Add(Finish.Value);
            return wSum > 0 ? aSum / wSum : double.NaN;
        }

        /// <summary>Parse GPX 1.1 waypoints. DTDs are refused (untrusted files).</summary>
        public static GeoCourse ParseGpx(string xml, string fallbackName = "Course")
        {
            var settings = new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null };
            var doc = new XmlDocument { XmlResolver = null };
            using (var reader = XmlReader.Create(new StringReader(xml), settings)) doc.Load(reader);
            var root = doc.DocumentElement;
            if (root == null || root.LocalName != "gpx") throw new FormatException("Not a GPX file");

            string name = fallbackName;
            GeoPoint? start = null, finish = null;
            var gates = new List<GeoGate>();
            foreach (XmlNode node in root.ChildNodes)
            {
                if (node.LocalName == "metadata")
                {
                    var n = Child(node, "name");
                    if (!string.IsNullOrWhiteSpace(n?.InnerText)) name = n.InnerText.Trim();
                    var mx = Child(node, "extensions");
                    start = PointAttr(Child(mx, "start"));
                    finish = PointAttr(Child(mx, "finish"));
                }
                else if (node.LocalName == "wpt" && node.Attributes != null)
                {
                    double lat = double.Parse(node.Attributes["lat"].Value, CultureInfo.InvariantCulture);
                    double lon = double.Parse(node.Attributes["lon"].Value, CultureInfo.InvariantCulture);
                    double alt = double.NaN;
                    var ele = Child(node, "ele");
                    if (ele != null && !double.TryParse(ele.InnerText, NumberStyles.Float, CultureInfo.InvariantCulture, out alt)) alt = double.NaN;
                    double width = 4.0;
                    var w = Child(Child(node, "extensions"), "width");
                    if (w != null) double.TryParse(w.InnerText, NumberStyles.Float, CultureInfo.InvariantCulture, out width);
                    var ext = Child(node, "extensions");
                    var source = GateSource.Planned; double unc = double.NaN;
                    switch (Child(ext, "source")?.InnerText?.Trim())
                    {
                        case "SURVEYED": source = GateSource.Surveyed; break;
                        case "MAP_ESTIMATE": source = GateSource.MapEstimate; break;
                    }
                    var sv = Child(ext, "survey");
                    if (source == GateSource.Surveyed)
                    {
                        // uncertainty = max(median accuracy, 2 × scatter), as in the Android GateSurvey.
                        if (sv?.Attributes?["acc"] != null && sv.Attributes["spread"] != null &&
                            double.TryParse(sv.Attributes["acc"].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var acc) &&
                            double.TryParse(sv.Attributes["spread"].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var spread))
                            unc = Math.Max(acc, 2 * spread);
                        else source = GateSource.MapEstimate; // no survey record: accuracy unknown
                    }
                    gates.Add(new GeoGate(new GeoPoint(lat, lon, alt), GateColor.Red, width, source, unc));
                }
            }
            if (gates.Count == 0) throw new FormatException("No gate waypoints in GPX file");
            return new GeoCourse(name, gates, start, finish);
        }

        static GeoPoint? PointAttr(XmlNode e)
        {
            if (e?.Attributes?["lat"] == null || e.Attributes["lon"] == null) return null;
            if (!double.TryParse(e.Attributes["lat"].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var lat) ||
                !double.TryParse(e.Attributes["lon"].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var lon)) return null;
            double alt = double.NaN;
            if (e.Attributes["ele"] != null && !double.TryParse(e.Attributes["ele"].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out alt)) alt = double.NaN;
            return new GeoPoint(lat, lon, alt);
        }

        static XmlNode Child(XmlNode parent, string localName)
        {
            if (parent == null) return null;
            foreach (XmlNode c in parent.ChildNodes) if (c.LocalName == localName) return c;
            return null;
        }
    }

    /// <summary>
    /// GPS speed from successive positions for the movement lock (Unity's
    /// LocationInfo has no speed field). Fixes worse than ±15 m are ignored.
    /// </summary>
    public sealed class MovementDetector
    {
        public const double UsableAccuracyM = 15.0;
        public const double LockKmh = 5.0;
        GeoPoint? _last; double _lastTime;
        public double? SpeedKmh { get; private set; }

        public void Add(GeoPoint p, double accuracyM, double timestampS)
        {
            if (accuracyM > UsableAccuracyM) return;
            if (_last.HasValue && timestampS - _lastTime >= 2.0)
            {
                SpeedKmh = Geo.DistanceM(_last.Value, p) / (timestampS - _lastTime) * 3.6;
                _last = p; _lastTime = timestampS;
            }
            else if (!_last.HasValue) { _last = p; _lastTime = timestampS; }
        }

        public bool Moving => SpeedKmh.HasValue && SpeedKmh.Value >= LockKmh;
    }
}
