import { useEffect, useRef, useState } from "react";
import { motion, useMotionValue, useSpring } from "framer-motion";

/**
 * Center of the eye sockets inside the shared PNG canvas (percentage coordinates).
 * Adjust these two numbers if custom /bot-body.png + /bot-eyes.png artwork has
 * a different eye placement.
 */
const EYE_SOCKET_ORIGIN = { xPct: 43.4, yPct: 70.2 };

interface EmaMascotProps {
  size?: number;
  isOpen?: boolean;
  trackCursor?: boolean;
}

export default function EmaMascot({ size = 76, isOpen = false, trackCursor = true }: EmaMascotProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const [useFallbackSvg, setUseFallbackSvg] = useState(false);
  const [eyeScaleY, setEyeScaleY] = useState(1);

  const rawX = useMotionValue(0);
  const rawY = useMotionValue(0);
  const eyeX = useSpring(rawX, { stiffness: 220, damping: 20, mass: 0.5 });
  const eyeY = useSpring(rawY, { stiffness: 220, damping: 20, mass: 0.5 });

  // Global mousemove throttled via requestAnimationFrame for cursor-tracking eyes.
  useEffect(() => {
    if (!trackCursor) {
      rawX.set(0);
      rawY.set(0);
      return;
    }

    let rafId: number | null = null;
    let latestClientX = 0;
    let latestClientY = 0;

    const maxX = (size / 76) * 6.2;
    const maxY = (size / 76) * 4.2;
    const maxDistance = 450;

    const updateEyeOffset = () => {
      rafId = null;
      const el = containerRef.current;
      if (!el) return;

      const rect = el.getBoundingClientRect();
      const originX = rect.left + (rect.width * EYE_SOCKET_ORIGIN.xPct) / 100;
      const originY = rect.top + (rect.height * EYE_SOCKET_ORIGIN.yPct) / 100;

      const dx = latestClientX - originX;
      const dy = latestClientY - originY;
      const dist = Math.hypot(dx, dy);

      if (dist < 1) {
        rawX.set(0);
        rawY.set(0);
        return;
      }

      const ratio = Math.min(dist / maxDistance, 1);
      const angle = Math.atan2(dy, dx);
      rawX.set(Math.cos(angle) * maxX * ratio);
      rawY.set(Math.sin(angle) * maxY * ratio);
    };

    const handleMouseMove = (e: MouseEvent) => {
      latestClientX = e.clientX;
      latestClientY = e.clientY;
      if (rafId === null) {
        rafId = window.requestAnimationFrame(updateEyeOffset);
      }
    };

    window.addEventListener("mousemove", handleMouseMove, { passive: true });
    return () => {
      window.removeEventListener("mousemove", handleMouseMove);
      if (rafId !== null) window.cancelAnimationFrame(rafId);
    };
  }, [size, trackCursor, rawX, rawY]);

  // Natural randomized blink loop + greeting blink on open.
  useEffect(() => {
    let mounted = true;
    const timers: number[] = [];

    const schedule = (fn: () => void, ms: number) => {
      const id = window.setTimeout(fn, ms);
      timers.push(id);
      return id;
    };

    const triggerSingleBlink = (onDone?: () => void) => {
      if (!mounted) return;
      setEyeScaleY(0.02);
      schedule(() => {
        if (!mounted) return;
        setEyeScaleY(1);
        if (onDone) onDone();
      }, 95);
    };

    const triggerBlinkCycle = () => {
      const shouldDoubleBlink = Math.random() < 0.25;
      triggerSingleBlink(() => {
        if (shouldDoubleBlink && mounted) {
          schedule(() => triggerSingleBlink(), 130);
        }
      });
    };

    const loopBlink = () => {
      const min = isOpen ? 2400 : 3500;
      const max = isOpen ? 3800 : 6000;
      const delay = min + Math.random() * (max - min);
      schedule(() => {
        if (!mounted) return;
        triggerBlinkCycle();
        loopBlink();
      }, delay);
    };

    if (isOpen) {
      schedule(() => {
        if (mounted) triggerSingleBlink();
      }, 350);
    }

    loopBlink();

    return () => {
      mounted = false;
      timers.forEach((id) => window.clearTimeout(id));
    };
  }, [isOpen]);

  return (
    <motion.div
      ref={containerRef}
      style={{ width: size, height: size }}
      className="relative select-none pointer-events-none"
      animate={{
        y: [0, -4, 0],
        scale: [1, 1.03, 1],
      }}
      transition={{
        duration: isOpen ? 2.8 : 3.0,
        ease: "easeInOut",
        repeat: Infinity,
      }}
    >
      {!useFallbackSvg ? (
        <>
          <img
            src="/bot-body.png"
            alt="Ema AI assistant"
            draggable={false}
            onError={() => setUseFallbackSvg(true)}
            className="absolute inset-0 h-full w-full object-contain pointer-events-none"
          />
          <motion.img
            src="/bot-eyes.png"
            alt=""
            aria-hidden="true"
            draggable={false}
            onError={() => setUseFallbackSvg(true)}
            style={{
              x: eyeX,
              y: eyeY,
              transformOrigin: `${EYE_SOCKET_ORIGIN.xPct}% ${EYE_SOCKET_ORIGIN.yPct}%`,
            }}
            animate={{ scaleY: eyeScaleY }}
            transition={{ duration: 0.09, ease: "easeInOut" }}
            className="absolute inset-0 h-full w-full object-contain pointer-events-none"
          />
        </>
      ) : (
        <FallbackEmaSvg eyeX={eyeX} eyeY={eyeY} eyeScaleY={eyeScaleY} />
      )}
    </motion.div>
  );
}

function FallbackEmaSvg({
  eyeX,
  eyeY,
  eyeScaleY,
}: {
  eyeX: ReturnType<typeof useSpring>;
  eyeY: ReturnType<typeof useSpring>;
  eyeScaleY: number;
}) {
  return (
    <div className="relative h-full w-full pointer-events-none">
      {/* Cute hooded tech sprite fallback until /bot-body.png + /bot-eyes.png are added */}
      <svg viewBox="0 0 100 100" className="absolute inset-0 h-full w-full drop-shadow-md">
        <defs>
          <linearGradient id="emaBodyGrad" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" stopColor="#1E293B" />
            <stop offset="100%" stopColor="#0F172A" />
          </linearGradient>
          <linearGradient id="emaRimGrad" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" stopColor="#38BDF8" />
            <stop offset="50%" stopColor="#3D5AFE" />
            <stop offset="100%" stopColor="#7C3AED" />
          </linearGradient>
        </defs>
        <path
          d="M50 12 C28 12 16 28 16 52 C16 74 28 86 50 86 C72 86 84 74 84 52 C84 28 72 12 50 12 Z"
          fill="url(#emaBodyGrad)"
          stroke="url(#emaRimGrad)"
          strokeWidth="3.5"
        />
        <ellipse cx="50" cy="57" rx="24" ry="17" fill="#060B14" />
      </svg>
      <motion.svg
        viewBox="0 0 100 100"
        className="absolute inset-0 h-full w-full"
        style={{
          x: eyeX,
          y: eyeY,
          transformOrigin: "50% 57%",
        }}
        animate={{ scaleY: eyeScaleY }}
        transition={{ duration: 0.09, ease: "easeInOut" }}
      >
        <ellipse cx="40" cy="57" rx="4.6" ry="6.2" fill="#3D5AFE" />
        <ellipse cx="60" cy="57" rx="4.6" ry="6.2" fill="#3D5AFE" />
        <circle cx="41.4" cy="54.8" r="1.5" fill="#ECFEFF" />
        <circle cx="61.4" cy="54.8" r="1.5" fill="#ECFEFF" />
      </motion.svg>
    </div>
  );
}
