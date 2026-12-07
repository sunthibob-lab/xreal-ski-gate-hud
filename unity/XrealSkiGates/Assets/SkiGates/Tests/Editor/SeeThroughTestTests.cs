using System;
using NUnit.Framework;
using SkiGates.Core;

namespace SkiGates.Tests
{
    public class SeeThroughTestTests
    {
        [Test] public void PoleMeshHasRealDimensionsAndOutwardFrontFaces()
        {
            SeeThroughTest.Cylinder(24, SeeThroughTest.PoleDiameterM / 2, SeeThroughTest.PoleHeightM, out var p, out var n, out var t);
            Assert.AreEqual(p.Length, n.Length);
            Assert.AreEqual(0, t.Length % 3);
            double minX = 1, maxX = -1, minY = 1, maxY = -1;
            for (int i = 0; i < p.Length; i += 3)
            {
                minX = Math.Min(minX, p[i]); maxX = Math.Max(maxX, p[i]);
                minY = Math.Min(minY, p[i + 1]); maxY = Math.Max(maxY, p[i + 1]);
            }
            Assert.AreEqual(0.027, maxX - minX, 1e-6);
            Assert.AreEqual(1.80, maxY - minY, 1e-6);
            // Unity front faces are clockwise as seen by the viewer, which makes Cross(b - a, c - a)
            // point toward the viewer (e.g. (0,0,0),(0,1,0),(1,1,0) seen from -Z gives (0,0,-1)).
            // So every triangle's cross product must point outward.
            for (int k = 0; k < t.Length; k += 3)
            {
                double[] a = V(p, t[k]), b = V(p, t[k + 1]), c = V(p, t[k + 2]);
                double[] ab = { b[0] - a[0], b[1] - a[1], b[2] - a[2] }, ac = { c[0] - a[0], c[1] - a[1], c[2] - a[2] };
                double[] cr = { ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0] };
                double[] centroid = { (a[0] + b[0] + c[0]) / 3, (a[1] + b[1] + c[1]) / 3 - 0.9, (a[2] + b[2] + c[2]) / 3 };
                // Outward: radial for side faces, ±Y for caps.
                double[] outward = Math.Abs(centroid[1]) > 0.8999 ? new[] { 0, Math.Sign(centroid[1]), 0.0 } : new[] { centroid[0], 0, centroid[2] };
                double dot = cr[0] * outward[0] + cr[1] * outward[1] + cr[2] * outward[2];
                Assert.Greater(dot, 0, "triangle " + k / 3 + " is wound for the inside");
            }
        }

        static double[] V(float[] p, int i) => new double[] { p[3 * i], p[3 * i + 1], p[3 * i + 2] };

        [Test] public void ApparentSizeMatchesGeometry()
        {
            Assert.AreEqual(0.309, SeeThroughTest.AngularSizeDeg(0.027, 5), 0.001);
            Assert.AreEqual(20.4, SeeThroughTest.AngularSizeDeg(1.8, 5), 0.1); // fits the Air 2's ~24° vertical FOV
            Assert.AreEqual(47.9, SeeThroughTest.PixelsPerDegree, 0.1);
            Assert.AreEqual(14.8, SeeThroughTest.ApproxPixels(0.027, 5), 0.1);
        }

        static SeeThroughTest.Readings Good() => new SeeThroughTest.Readings
        {
            XrDevice = "XREAL", XrDeviceActive = true, DisplayRunning = true, ProviderSaysOpaque = false,
            CameraStereo = true, StereoMode = "SinglePassInstanced", RenderPasses = 1, EyeSeparationM = 0.064,
            HeadTracking = true, ClearIsSolidColor = true, DistanceM = 5,
        };

        [Test] public void AllChecksPassForATransparentStereoSetup()
        {
            var checks = SeeThroughTest.Evaluate(Good());
            foreach (var c in checks)
                if (c.Name != "Glasses") Assert.AreEqual(SeeThroughTest.Verdict.Pass, c.Verdict, c.Name + ": " + c.Detail);
            var report = SeeThroughTest.Report(Good(), checks);
            StringAssert.Contains("eye separation 64.0 mm", report);
            StringAssert.Contains("Position is NOT tracked", report);
            StringAssert.Contains("not for use while skiing", report);
        }

        [Test] public void FailsOnAnythingThatWouldHideTheRealWorld()
        {
            var r = Good(); r.ClearR = 0.2f;
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Background"));
            r = Good(); r.ClearIsSolidColor = false; r.SkyboxSet = true;
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Background"));
            r = Good(); r.UnexpectedRenderers = 1; r.UnexpectedNames.Add("Video quad");
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Scene content"));
            r = Good(); r.ProviderSaysOpaque = true;
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Provider"));
        }

        [Test] public void NoXrOrMonoIsReportedNotHidden()
        {
            var r = new SeeThroughTest.Readings { ClearIsSolidColor = true, DistanceM = 3 }; // e.g. Unity Editor without XR
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "XR display"));
            Assert.AreEqual(SeeThroughTest.Verdict.Unknown, Find(r, "Provider"));
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Stereo"));
            Assert.AreEqual(SeeThroughTest.Verdict.Fail, Find(r, "Head tracking"));
            r = Good(); r.EyeSeparationM = 0; // both eyes rendered from the same point: no depth
            Assert.AreEqual(SeeThroughTest.Verdict.Unknown, Find(r, "Stereo"));
        }

        [Test] public void GlassesLineSaysWhetherAnythingCanBeAnchored()
        {
            var r = Good(); r.Glasses = "XREAL_DEVICE_TYPE_AIR2"; r.TrackingMode = "MODE_3DOF"; r.PositionTracking = false; r.GlassesCamera = false;
            StringAssert.Contains("NO position tracking (3DoF): nothing can be anchored", SeeThroughTest.Report(r, SeeThroughTest.Evaluate(r)));
            r.Glasses = null;
            StringAssert.Contains("SDK not compiled in", SeeThroughTest.Report(r, SeeThroughTest.Evaluate(r)));
        }

        [Test] public void VisibilityCyclesThroughBlankFrame()
        {
            var v = SeeThroughTest.Visible.Both;
            v = SeeThroughTest.Next(v); Assert.AreEqual(SeeThroughTest.Visible.RedOnly, v);
            v = SeeThroughTest.Next(v); v = SeeThroughTest.Next(v); Assert.AreEqual(SeeThroughTest.Visible.None, v);
            Assert.AreEqual(SeeThroughTest.Visible.Both, SeeThroughTest.Next(v));
        }

        static SeeThroughTest.Verdict Find(SeeThroughTest.Readings r, string name)
        {
            foreach (var c in SeeThroughTest.Evaluate(r)) if (c.Name == name) return c.Verdict;
            throw new AssertionException("no check " + name);
        }
    }
}
