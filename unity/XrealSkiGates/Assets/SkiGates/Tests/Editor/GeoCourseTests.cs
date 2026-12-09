using NUnit.Framework;
using SkiGates.Core;

namespace SkiGates.Tests
{
    public class GeoCourseTests
    {
        const string Gpx = @"<?xml version=""1.0"" encoding=""UTF-8""?>
<gpx version=""1.1"" creator=""XREAL Ski Gate HUD"" xmlns=""http://www.topografix.com/GPX/1/1"" xmlns:sgh=""https://github.com/sunthibob-lab/xreal-ski-gate-hud/gpx/1"">
  <metadata><name>GS test</name><extensions><sgh:kind>course</sgh:kind></extensions></metadata>
  <wpt lat=""47.1300000"" lon=""10.2650000""><name>G1</name><type>RED</type><extensions><sgh:width>4.50</sgh:width></extensions></wpt>
  <wpt lat=""47.1298000"" lon=""10.2650500""><name>G2</name><type>BLUE</type><extensions><sgh:width>4.50</sgh:width></extensions></wpt>
  <wpt lat=""47.1296000"" lon=""10.2650000""><name>G3</name><type>RED</type><extensions><sgh:width>4.50</sgh:width></extensions></wpt>
</gpx>";

        [Test] public void ParsesAndroidExportedCourse()
        {
            var c = GeoCourse.ParseGpx(Gpx);
            Assert.AreEqual("GS test", c.Name);
            Assert.AreEqual(3, c.Gates.Count);
            Assert.AreEqual(GateColor.Red, c.Gates[0].Color);
            Assert.AreEqual(GateColor.Blue, c.Gates[1].Color);
            Assert.AreEqual(4.5, c.Gates[0].WidthM, 1e-9);
            Assert.AreEqual(180.0, c.DirectionDeg(1), 0.5); // gate 1 -> gate 3 is due south
        }

        [Test] public void ReadsGateSourceFromAndroidExport()
        {
            var xml = Gpx.Replace("<sgh:width>4.50</sgh:width></extensions></wpt>\n  <wpt lat=\"47.1298000\"",
                "<sgh:width>4.50</sgh:width><sgh:source>SURVEYED</sgh:source><sgh:survey n=\"20\" acc=\"2.80\" spread=\"1.70\" time=\"2026-01-01T00:00:00Z\" dur=\"25.0\"/></extensions></wpt>\n  <wpt lat=\"47.1298000\"");
            var c = GeoCourse.ParseGpx(xml);
            Assert.AreEqual(GateSource.Surveyed, c.Gates[0].Source);
            Assert.AreEqual(3.4, c.Gates[0].UncertaintyM, 1e-9);
            Assert.IsTrue(c.Gates[0].Verified);
            Assert.AreEqual(GateSource.Planned, c.Gates[1].Source); // no source: an older file
        }

        [Test] public void ReadsElevationAndStartFinish()
        {
            var xml = Gpx.Replace("<sgh:kind>course</sgh:kind>",
                    "<sgh:kind>course</sgh:kind><sgh:start lat=\"47.1302000\" lon=\"10.2650000\" ele=\"1210.5\"/><sgh:finish lat=\"47.1294000\" lon=\"10.2650000\"/>")
                .Replace("<name>G1</name>", "<ele>1208.0</ele><name>G1</name>");
            var c = GeoCourse.ParseGpx(xml);
            Assert.AreEqual(1208.0, c.Gates[0].Point.Alt, 1e-9);
            Assert.IsTrue(c.Gates[0].Point.HasAlt);
            Assert.IsFalse(c.Gates[1].Point.HasAlt); // no <ele>: unknown, not zero
            Assert.IsTrue(c.Start.HasValue);
            Assert.AreEqual(1210.5, c.Start.Value.Alt, 1e-9);
            Assert.IsTrue(c.Finish.HasValue);
            Assert.IsFalse(c.Finish.Value.HasAlt);
            Assert.IsFalse(GeoCourse.ParseGpx(Gpx).Start.HasValue);
            var proj = new LocalProjection(c.Gates[0].Point);
            Assert.AreEqual(1208.0, c.EstimateGroundAlt(proj, 0, 0), 0.01); // at gate 1
            proj.ToLocal(c.Start.Value, out var se, out var sn);
            Assert.AreEqual(1210.5, c.EstimateGroundAlt(proj, se, sn), 0.01);
            Assert.IsTrue(double.IsNaN(GeoCourse.ParseGpx(Gpx).EstimateGroundAlt(proj, 0, 0)));
        }

        [Test] public void ProjectionMatchesHaversine()
        {
            var a = new GeoPoint(47.13, 10.265);
            var b = new GeoPoint(47.1312, 10.2671);
            new LocalProjection(a).ToLocal(b, out double e, out double n);
            Assert.AreEqual(Geo.DistanceM(a, b), System.Math.Sqrt(e * e + n * n), 0.1);
        }

        [Test] public void RejectsDoctype()
        {
            Assert.Catch(() => GeoCourse.ParseGpx(@"<?xml version=""1.0""?><!DOCTYPE gpx [<!ENTITY x ""y"">]><gpx>&x;</gpx>"));
        }

        [Test] public void MovementLockFromPositions()
        {
            var m = new MovementDetector();
            var p0 = new GeoPoint(47.13, 10.265);
            m.Add(p0, 5, 0);
            Assert.IsFalse(m.Moving);
            m.Add(new GeoPoint(47.13 - 20 / 111195.0, 10.265), 5, 3); // 20 m in 3 s = 24 km/h
            Assert.IsTrue(m.Moving);
            m.Add(new GeoPoint(47.13, 10.265), 50, 6); // poor accuracy: ignored
            Assert.IsTrue(m.Moving);
        }
    }
}
