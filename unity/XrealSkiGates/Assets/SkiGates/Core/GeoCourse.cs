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
        public GeoPoint(double lat, double lon)
        {
            if (lat < -90 || lat > 90) throw new ArgumentOutOfRangeException(nameof(lat));
            if (lon < -180 || lon > 180) throw new ArgumentOutOfRangeException(nameof(lon));
            Lat = lat; Lon = lon;
        }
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

    public sealed class GeoGate
    {
        public readonly GeoPoint Point;
        public readonly GateColor Color;
        public readonly double WidthM;
        public GeoGate(GeoPoint point, GateColor color, double widthM) { Point = point; Color = color; WidthM = widthM; }
    }

    /// <summary>
    /// A gate course by geographic coordinates, as exported from the Android app
    /// (GPX waypoints with type RED/BLUE). Colours always alternate.
    /// </summary>
    public sealed class GeoCourse
    {
        public readonly string Name;
        public readonly IReadOnlyList<GeoGate> Gates;

        public GeoCourse(string name, IReadOnlyList<GeoGate> gates)
        {
            Name = name;
            var list = new List<GeoGate>(gates.Count);
            for (int i = 0; i < gates.Count; i++)
                list.Add(new GeoGate(gates[i].Point, i % 2 == 0 ? GateColor.Red : GateColor.Blue, gates[i].WidthM));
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

        /// <summary>Parse GPX 1.1 waypoints. DTDs are refused (untrusted files).</summary>
        public static GeoCourse ParseGpx(string xml, string fallbackName = "Course")
        {
            var settings = new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null };
            var doc = new XmlDocument { XmlResolver = null };
            using (var reader = XmlReader.Create(new StringReader(xml), settings)) doc.Load(reader);
            var root = doc.DocumentElement;
            if (root == null || root.LocalName != "gpx") throw new FormatException("Not a GPX file");

            string name = fallbackName;
            var gates = new List<GeoGate>();
            foreach (XmlNode node in root.ChildNodes)
            {
                if (node.LocalName == "metadata")
                {
                    var n = Child(node, "name");
                    if (!string.IsNullOrWhiteSpace(n?.InnerText)) name = n.InnerText.Trim();
                }
                else if (node.LocalName == "wpt" && node.Attributes != null)
                {
                    double lat = double.Parse(node.Attributes["lat"].Value, CultureInfo.InvariantCulture);
                    double lon = double.Parse(node.Attributes["lon"].Value, CultureInfo.InvariantCulture);
                    double width = 4.0;
                    var w = Child(Child(node, "extensions"), "width");
                    if (w != null) double.TryParse(w.InnerText, NumberStyles.Float, CultureInfo.InvariantCulture, out width);
                    gates.Add(new GeoGate(new GeoPoint(lat, lon), GateColor.Red, width));
                }
            }
            if (gates.Count == 0) throw new FormatException("No gate waypoints in GPX file");
            return new GeoCourse(name, gates);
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
