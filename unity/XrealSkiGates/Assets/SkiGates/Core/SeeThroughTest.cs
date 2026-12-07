using System;
using System.Collections.Generic;
using System.Globalization;
using System.Text;

namespace SkiGates.Core
{
    /// <summary>
    /// Engine-free parts of the see-through test scene: real slalom-pole dimensions, the pole
    /// mesh, apparent sizes, and the self-check report. Kept here so they are unit tested
    /// outside Unity (unity/ci/CoreTests).
    /// </summary>
    public static class SeeThroughTest
    {
        /// <summary>Slalom pole: 27 mm round plastic tube (the common FIS slalom size).</summary>
        public const double PoleDiameterM = 0.027;
        /// <summary>Length of pole above the snow for a typical slalom pole.</summary>
        public const double PoleHeightM = 1.80;
        /// <summary>Horizontal gap between the red and the blue test pole.</summary>
        public const double PoleGapM = 1.0;
        /// <summary>Distances the test cycles through (metres in front of the viewer).</summary>
        public static readonly double[] DistancesM = { 3, 5, 8, 12 };
        public const int DefaultDistanceIndex = 1;

        /// <summary>
        /// XREAL's published Air 2 field of view (46° diagonal) and per-eye panel (1920 × 1080).
        /// Used only to show the expected apparent size; the real projection comes from the SDK.
        /// </summary>
        public const double Air2DiagonalFovDeg = 46.0;
        public const int Air2PanelW = 1920, Air2PanelH = 1080;

        public static double PixelsPerDegree =>
            Math.Sqrt((double)Air2PanelW * Air2PanelW + (double)Air2PanelH * Air2PanelH) / Air2DiagonalFovDeg;

        /// <summary>Angle subtended by an object of <paramref name="sizeM"/> at <paramref name="distanceM"/>.</summary>
        public static double AngularSizeDeg(double sizeM, double distanceM) =>
            2 * Math.Atan(sizeM / (2 * distanceM)) * 180 / Math.PI;

        /// <summary>Expected size on the Air 2 panel, in pixels (approximate, from the published FOV).</summary>
        public static double ApproxPixels(double sizeM, double distanceM) => AngularSizeDeg(sizeM, distanceM) * PixelsPerDegree;

        public enum Visible { Both, RedOnly, BlueOnly, None }

        public static Visible Next(Visible v) => (Visible)(((int)v + 1) % 4);

        public static string Describe(Visible v) => v switch
        {
            Visible.Both => "red + blue",
            Visible.RedOnly => "red only",
            Visible.BlueOnly => "blue only",
            _ => "NONE (blank frame: the glasses should look like plain tinted lenses)",
        };

        /// <summary>
        /// Closed cylinder along +Y from y = 0 to <paramref name="height"/>: side quads with smooth
        /// outward normals plus flat caps, so a lit shader shades it like a round tube.
        /// Arrays are flat: positions/normals xyz per vertex, triangles as index triples
        /// (clockwise seen from outside, Unity's front-face winding).
        /// </summary>
        public static void Cylinder(int segments, double radius, double height,
            out float[] positions, out float[] normals, out int[] triangles)
        {
            if (segments < 3) throw new ArgumentOutOfRangeException(nameof(segments));
            var p = new List<float>(); var n = new List<float>(); var t = new List<int>();
            void V(double x, double y, double z, double nx, double ny, double nz)
            {
                p.Add((float)x); p.Add((float)y); p.Add((float)z);
                n.Add((float)nx); n.Add((float)ny); n.Add((float)nz);
            }
            // Side: two rings with radial normals (segments + 1 columns so the seam has its own vertices).
            for (int i = 0; i <= segments; i++)
            {
                double a = 2 * Math.PI * i / segments, c = Math.Cos(a), s = Math.Sin(a);
                V(radius * c, 0, radius * s, c, 0, s);
                V(radius * c, height, radius * s, c, 0, s);
            }
            for (int i = 0; i < segments; i++)
            {
                int b0 = 2 * i, t0 = b0 + 1, b1 = b0 + 2, t1 = b0 + 3;
                // Angle grows counter-clockwise seen from above (+Y); clockwise from outside is b0, t0, t1.
                t.Add(b0); t.Add(t0); t.Add(t1);
                t.Add(b0); t.Add(t1); t.Add(b1);
            }
            // Caps.
            foreach (var top in new[] { false, true })
            {
                double y = top ? height : 0, ny = top ? 1 : -1;
                int centre = p.Count / 3;
                V(0, y, 0, 0, ny, 0);
                for (int i = 0; i < segments; i++)
                {
                    double a = 2 * Math.PI * i / segments;
                    V(radius * Math.Cos(a), y, radius * Math.Sin(a), 0, ny, 0);
                }
                for (int i = 0; i < segments; i++)
                {
                    int a = centre + 1 + i, b = centre + 1 + (i + 1) % segments;
                    if (top) { t.Add(centre); t.Add(b); t.Add(a); }
                    else { t.Add(centre); t.Add(a); t.Add(b); }
                }
            }
            positions = p.ToArray(); normals = n.ToArray(); triangles = t.ToArray();
        }

        /// <summary>What the running scene reports about itself. Filled by the Unity side.</summary>
        public sealed class Readings
        {
            public string XrDevice = "";          // XRSettings.loadedDeviceName
            public bool XrDeviceActive;           // XRSettings.isDeviceActive
            public bool DisplayRunning;           // XRDisplaySubsystem.running
            public bool? ProviderSaysOpaque;      // XRDisplaySubsystem.displayOpaque (null: no display subsystem)
            public bool CameraStereo;             // Camera.stereoEnabled
            public string StereoMode = "";        // XRSettings.stereoRenderingMode
            public int RenderPasses;              // XRDisplaySubsystem.GetRenderPassCount()
            public double? EyeSeparationM;        // from the left/right stereo view matrices
            public bool HeadTracking;             // HeadPoseDriver.IsTracking
            public float ClearR, ClearG, ClearB, ClearA;
            public bool ClearIsSolidColor;
            public bool SkyboxSet;
            public int UnexpectedRenderers;       // active renderers not created by the test
            public List<string> UnexpectedNames = new List<string>();
            public double DistanceM;
            public Visible Visible;
            // From the XREAL SDK (XREALPlugin), null when the SDK is not compiled in:
            public string Glasses;                // GetDeviceType()
            public string TrackingMode;           // GetTrackingType()
            public bool? PositionTracking;        // IsHMDFeatureSupported(..._HEAD_TRACKING_POSITION)
            public bool? GlassesCamera;           // IsHMDFeatureSupported(XREAL_FEATURE_RGB_CAMERA)
        }

        public enum Verdict { Pass, Fail, Unknown, Info }

        public sealed class Check
        {
            public readonly string Name; public readonly Verdict Verdict; public readonly string Detail;
            public Check(string name, Verdict v, string detail) { Name = name; Verdict = v; Detail = detail; }
        }

        /// <summary>
        /// Turns readings into pass/fail lines. Only what software can see is judged here; what the
        /// eye sees through the lenses is the user's checklist (docs/SEE_THROUGH_TEST.md).
        /// </summary>
        public static List<Check> Evaluate(Readings r)
        {
            var c = new List<Check>();
            bool black = r.ClearR == 0 && r.ClearG == 0 && r.ClearB == 0;
            c.Add(new Check("Background", r.ClearIsSolidColor && black && !r.SkyboxSet ? Verdict.Pass : Verdict.Fail,
                string.Format(CultureInfo.InvariantCulture, "{0} RGBA({1:0.##},{2:0.##},{3:0.##},{4:0.##}){5}",
                    r.ClearIsSolidColor ? "solid colour" : "NOT solid colour", r.ClearR, r.ClearG, r.ClearB, r.ClearA,
                    r.SkyboxSet ? ", skybox set" : "")));
            c.Add(new Check("Scene content", r.UnexpectedRenderers == 0 ? Verdict.Pass : Verdict.Fail,
                r.UnexpectedRenderers == 0 ? "only the 2 poles and this text; no camera feed, video or backdrop"
                    : r.UnexpectedRenderers + " other renderer(s): " + string.Join(", ", r.UnexpectedNames)));
            c.Add(new Check("XR display", !r.XrDeviceActive || !r.DisplayRunning ? Verdict.Fail : Verdict.Pass,
                (string.IsNullOrEmpty(r.XrDevice) ? "no XR device loaded" : r.XrDevice) +
                (r.DisplayRunning ? ", display running" : ", display NOT running")));
            c.Add(new Check("Provider", r.ProviderSaysOpaque == null ? Verdict.Unknown
                    : r.ProviderSaysOpaque.Value ? Verdict.Fail : Verdict.Pass,
                r.ProviderSaysOpaque == null ? "no display subsystem to ask"
                    : r.ProviderSaysOpaque.Value ? "reports an OPAQUE display" : "reports a see-through (non-opaque) display"));
            string sep = r.EyeSeparationM.HasValue
                ? string.Format(CultureInfo.InvariantCulture, ", eye separation {0:0.0} mm", r.EyeSeparationM.Value * 1000) : "";
            var stereoOk = r.CameraStereo && r.EyeSeparationM.HasValue && r.EyeSeparationM.Value > 0.04 && r.EyeSeparationM.Value < 0.08;
            c.Add(new Check("Stereo", stereoOk ? Verdict.Pass : r.CameraStereo ? Verdict.Unknown : Verdict.Fail,
                (r.CameraStereo ? "two eye views" : "camera is NOT rendering in stereo") +
                (string.IsNullOrEmpty(r.StereoMode) ? "" : ", " + r.StereoMode) +
                (r.RenderPasses > 0 ? ", " + r.RenderPasses + " pass(es)" : "") + sep));
            c.Add(new Check("Head tracking", r.HeadTracking ? Verdict.Pass : Verdict.Fail,
                (r.HeadTracking ? "3DoF rotation from the glasses" : "no head rotation received") +
                ". Position is NOT tracked; the poles are not anchored to the room"));
            c.Add(new Check("Glasses", Verdict.Info, r.Glasses == null ? "XREAL SDK not compiled in: cannot ask the glasses"
                : r.Glasses + ", tracking " + (r.TrackingMode ?? "?") +
                  (r.PositionTracking == true ? ", position tracking SUPPORTED (6DoF hardware)" : ", NO position tracking (3DoF): nothing can be anchored to the world") +
                  (r.GlassesCamera == true ? ", has an RGB camera" : ", no RGB camera on the glasses")));
            return c;
        }

        public static string Report(Readings r, List<Check> checks)
        {
            var sb = new StringBuilder();
            sb.Append("SEE-THROUGH TEST  ·  stand still  ·  not for use while skiing\n");
            foreach (var ch in checks)
                sb.Append(ch.Verdict == Verdict.Pass ? "OK   " : ch.Verdict == Verdict.Fail ? "FAIL " : ch.Verdict == Verdict.Info ? "     " : "??   ")
                  .Append(ch.Name).Append(": ").Append(ch.Detail).Append('\n');
            sb.Append(string.Format(CultureInfo.InvariantCulture,
                "Poles: Ø{0:0} mm × {1:0.00} m, {2:0.#} m apart, {3:0} m ahead ({4}); each ≈ {5:0.##}° wide ≈ {6:0} px\n",
                PoleDiameterM * 1000, PoleHeightM, PoleGapM, r.DistanceM, Describe(r.Visible),
                AngularSizeDeg(PoleDiameterM, r.DistanceM), ApproxPixels(PoleDiameterM, r.DistanceM)));
            sb.Append("Tap: hide/show text · swipe up/down: distance · swipe left/right: which poles · App: recenter");
            return sb.ToString();
        }
    }
}
