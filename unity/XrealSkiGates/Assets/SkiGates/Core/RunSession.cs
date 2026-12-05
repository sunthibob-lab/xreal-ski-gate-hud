using System;

namespace SkiGates.Core
{
    public enum RunStatus { Ready, Running, Paused, Finished }

    /// <summary>Drives one slalom run. Call from a single thread (Unity main thread).</summary>
    public sealed class RunSession
    {
        readonly int _seed;

        public RunSession(CourseLevel level, int seed = 7)
        {
            _seed = seed;
            Course = Course.Generate(level, seed);
            Motion = new SimulatedMotionSource(level.DefaultSpeedKmh);
            ApplyLimits(level);
        }

        public Course Course { get; private set; }
        public SimulatedMotionSource Motion { get; }
        public RunStatus Status { get; private set; } = RunStatus.Ready;
        public double DistanceM { get; private set; }
        public double ElapsedSeconds { get; private set; }
        public int GatesPassed { get; private set; }
        public double LastGatePassedAt { get; private set; } = -10;

        public event Action<Gate> GatePassed;
        public event Action Finished;

        public int TotalGates => Course.Gates.Count;
        public double LateralM => Course.LateralAt(DistanceM);
        public bool HasNextGate => GatesPassed < Course.Gates.Count;
        public Gate NextGate => HasNextGate ? Course.Gates[GatesPassed] : Course.Finish;
        public GateColor CurrentGateColor => HasNextGate ? NextGate.Color : GateColor.Finish;

        public void Start()
        {
            switch (Status)
            {
                case RunStatus.Ready:
                case RunStatus.Paused: Status = RunStatus.Running; break;
                case RunStatus.Finished: Reset(); Status = RunStatus.Running; break;
            }
        }

        public void Pause()
        {
            if (Status == RunStatus.Running) Status = RunStatus.Paused;
        }

        public void ToggleStartPause()
        {
            if (Status == RunStatus.Running) Pause(); else Start();
        }

        public void Reset()
        {
            Status = RunStatus.Ready;
            DistanceM = 0; ElapsedSeconds = 0; GatesPassed = 0; LastGatePassedAt = -10;
            Motion.Reset();
        }

        /// <summary>Switch difficulty; refused while running.</summary>
        public bool SelectLevel(CourseLevel level)
        {
            if (Status == RunStatus.Running) return false;
            Course = Course.Generate(level, _seed);
            ApplyLimits(level);
            Motion.SetTarget(level.DefaultSpeedKmh);
            Reset();
            return true;
        }

        public void AdjustSpeed(double deltaKmh) => Motion.AdjustTarget(deltaKmh);

        public void Update(double dtSeconds)
        {
            double dt = Math.Max(0, Math.Min(0.1, dtSeconds));
            bool running = Status == RunStatus.Running;
            Motion.Step(dt, running);
            if (!running) return;

            ElapsedSeconds += dt;
            DistanceM += Motion.SpeedMps * dt;
            while (GatesPassed < Course.Gates.Count && DistanceM >= Course.Gates[GatesPassed].DistanceM)
            {
                var g = Course.Gates[GatesPassed];
                GatesPassed++;
                LastGatePassedAt = ElapsedSeconds;
                GatePassed?.Invoke(g);
            }
            if (DistanceM >= Course.LengthM)
            {
                DistanceM = Course.LengthM;
                Status = RunStatus.Finished;
                Motion.Reset();
                Finished?.Invoke();
            }
        }

        void ApplyLimits(CourseLevel level)
        {
            Motion.MinKmh = level.MinSpeedKmh;
            Motion.MaxKmh = level.MaxSpeedKmh;
        }
    }
}
