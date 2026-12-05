// Pure C# (no UnityEngine): course model shared by the Unity front-end and its tests.
// Mirrors android/core/.../Course.kt so both apps behave identically.
using System;
using System.Collections.Generic;

namespace SkiGates.Core
{
    public enum GateColor { Red, Blue, Finish }

    /// <summary>Difficulty preset. Distances in metres, speeds in km/h.</summary>
    public sealed class CourseLevel
    {
        public static readonly CourseLevel Beginner = new CourseLevel("Beginner", 12, 16.0, 2.0, 4.5, 25, 10, 45);
        public static readonly CourseLevel Advanced = new CourseLevel("Advanced", 24, 11.0, 3.6, 3.5, 45, 20, 90);
        public static readonly IReadOnlyList<CourseLevel> All = new[] { Beginner, Advanced };

        public string DisplayName { get; }
        public int GateCount { get; }
        public double GateSpacingM { get; }
        public double LateralOffsetM { get; }
        public double GateWidthM { get; }
        public double DefaultSpeedKmh { get; }
        public double MinSpeedKmh { get; }
        public double MaxSpeedKmh { get; }

        CourseLevel(string name, int gates, double spacing, double offset, double width,
            double defaultKmh, double minKmh, double maxKmh)
        {
            DisplayName = name; GateCount = gates; GateSpacingM = spacing; LateralOffsetM = offset;
            GateWidthM = width; DefaultSpeedKmh = defaultKmh; MinSpeedKmh = minKmh; MaxSpeedKmh = maxKmh;
        }

        public CourseLevel Next()
        {
            for (int i = 0; i < All.Count; i++)
                if (ReferenceEquals(All[i], this)) return All[(i + 1) % All.Count];
            return Beginner;
        }

        public override string ToString() => DisplayName;
    }

    /// <summary>Two poles <see cref="WidthM"/> apart, centred on <see cref="CenterX"/>, with a panel between them.</summary>
    public readonly struct Gate
    {
        public readonly int Index;
        public readonly double DistanceM;
        public readonly double CenterX;
        public readonly double WidthM;
        public readonly GateColor Color;

        public Gate(int index, double distanceM, double centerX, double widthM, GateColor color)
        {
            Index = index; DistanceM = distanceM; CenterX = centerX; WidthM = widthM; Color = color;
        }
    }

    public sealed class Course
    {
        /// <summary>First gate sits this far after the start so it is seen approaching.</summary>
        public const double LeadInM = 25.0;

        public CourseLevel Level { get; }
        public IReadOnlyList<Gate> Gates { get; }
        public Gate Finish { get; }
        public double LengthM => Finish.DistanceM;

        Course(CourseLevel level, IReadOnlyList<Gate> gates, Gate finish)
        {
            Level = level; Gates = gates; Finish = finish;
        }

        /// <summary>
        /// Lateral position of the racing line: passes through every gate centre with
        /// cosine easing between gates, giving the slalom weave.
        /// </summary>
        public double LateralAt(double distanceM)
        {
            if (distanceM <= 0) return 0;
            double prevD = 0, prevX = 0;
            for (int i = 0; i <= Gates.Count; i++)
            {
                var g = i < Gates.Count ? Gates[i] : Finish;
                if (distanceM <= g.DistanceM)
                {
                    double t = (distanceM - prevD) / (g.DistanceM - prevD);
                    double eased = (1 - Math.Cos(t * Math.PI)) / 2;
                    return prevX + (g.CenterX - prevX) * eased;
                }
                prevD = g.DistanceM; prevX = g.CenterX;
            }
            return Finish.CenterX;
        }

        public static Course Generate(CourseLevel level, int seed = 7)
        {
            var rnd = new Random(seed);
            var gates = new List<Gate>(level.GateCount);
            for (int i = 0; i < level.GateCount; i++)
            {
                double side = i % 2 == 0 ? -1 : 1;
                double jitter = (rnd.NextDouble() - 0.5) * 0.6 * level.LateralOffsetM;
                double spacingJitter = (rnd.NextDouble() - 0.5) * 0.25 * level.GateSpacingM;
                gates.Add(new Gate(i,
                    LeadInM + i * level.GateSpacingM + (i == 0 ? 0 : spacingJitter),
                    side * level.LateralOffsetM + jitter,
                    level.GateWidthM,
                    i % 2 == 0 ? GateColor.Red : GateColor.Blue));
            }
            var finish = new Gate(level.GateCount, gates[gates.Count - 1].DistanceM + level.GateSpacingM * 1.6,
                0, 7.0, GateColor.Finish);
            return new Course(level, gates, finish);
        }
    }
}
