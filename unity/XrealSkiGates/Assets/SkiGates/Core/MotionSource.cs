using System;

namespace SkiGates.Core
{
    /// <summary>
    /// Supplies forward speed to a <see cref="RunSession"/>. Version 1 ships only
    /// <see cref="SimulatedMotionSource"/>; this is the seam for GPS or external sensors later.
    /// </summary>
    public interface IMotionSource
    {
        double SpeedMps { get; }
        string Label { get; }
        void Step(double dtSeconds, bool active);
        void Reset();
    }

    /// <summary>User-selected target speed, approached with limited acceleration for smooth motion.</summary>
    public sealed class SimulatedMotionSource : IMotionSource
    {
        readonly double _accelKmhPerS;
        readonly double _brakeKmhPerS;
        double _currentKmh;

        public SimulatedMotionSource(double targetKmh, double accelKmhPerS = 12, double brakeKmhPerS = 25)
        {
            TargetKmh = targetKmh; _accelKmhPerS = accelKmhPerS; _brakeKmhPerS = brakeKmhPerS;
        }

        public double TargetKmh { get; private set; }
        public double MinKmh { get; set; } = 5;
        public double MaxKmh { get; set; } = 120;
        public double SpeedKmh => _currentKmh;
        public double SpeedMps => _currentKmh / 3.6;
        public string Label => "SIM";

        public void SetTarget(double kmh) => TargetKmh = Math.Max(MinKmh, Math.Min(MaxKmh, kmh));
        public void AdjustTarget(double deltaKmh) => SetTarget(TargetKmh + deltaKmh);

        public void Step(double dtSeconds, bool active)
        {
            double goal = active ? TargetKmh : 0;
            double diff = goal - _currentKmh;
            double rate = diff >= 0 ? _accelKmhPerS : _brakeKmhPerS;
            double delta = Math.Min(Math.Abs(diff), rate * dtSeconds);
            _currentKmh += diff >= 0 ? delta : -delta;
        }

        public void Reset() => _currentKmh = 0;
    }
}
