interface ConfettiParticle {
    x: number;
    y: number;
    vx: number;
    vy: number;
    size: number;
    aspect: number;
    color: string;
    rotation: number;
    rotationSpeed: number;
    tiltAngle: number;
    tiltSpeed: number;
    opacity: number;
}

const COLORS = ['#2ecc71', '#f1c40f', '#3498db', '#e74c3c', '#9b59b6', '#1abc9c', '#ff7f50', '#ff4fa3'];

export function launchConfetti(): () => void {
    if (typeof window === 'undefined' || typeof document === 'undefined') {
        return () => {};
    }
    if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
        return () => {};
    }

    const canvas = document.createElement('canvas');
    canvas.setAttribute('data-testid', 'confetti-canvas');
    canvas.style.position = 'fixed';
    canvas.style.top = '0';
    canvas.style.left = '0';
    canvas.style.width = '100%';
    canvas.style.height = '100%';
    canvas.style.pointerEvents = 'none';
    canvas.style.zIndex = '9999';
    document.body.appendChild(canvas);

    const ctx = canvas.getContext('2d');
    if (!ctx) {
        canvas.remove();
        return () => {};
    }

    const dpr = window.devicePixelRatio || 1;
    let width = window.innerWidth;
    let height = window.innerHeight;
    const resize = () => {
        width = window.innerWidth;
        height = window.innerHeight;
        canvas.width = width * dpr;
        canvas.height = height * dpr;
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();
    window.addEventListener('resize', resize);

    const particles: ConfettiParticle[] = [];
    const spawnBurst = (originX: number, originY: number, baseAngle: number, count: number, spread = 1.0, speedBoost = 1) => {
        for (let i = 0; i < count; i++) {
            const angle = baseAngle + (Math.random() - 0.5) * spread;
            const speed = (8 + Math.random() * 13) * speedBoost;
            particles.push({
                x: originX,
                y: originY,
                vx: Math.cos(angle) * speed,
                vy: Math.sin(angle) * speed,
                size: 7 + Math.random() * 8,
                aspect: 0.4 + Math.random() * 0.5,
                color: COLORS[Math.floor(Math.random() * COLORS.length)],
                rotation: Math.random() * Math.PI * 2,
                rotationSpeed: (Math.random() - 0.5) * 0.28,
                tiltAngle: Math.random() * Math.PI * 2,
                tiltSpeed: 0.08 + Math.random() * 0.14,
                opacity: 1
            });
        }
    };

    const spawnTopShower = (count: number) => {
        for (let i = 0; i < count; i++) {
            particles.push({
                x: Math.random() * width,
                y: -10 - Math.random() * 80,
                vx: (Math.random() - 0.5) * 4,
                vy: 2 + Math.random() * 5,
                size: 7 + Math.random() * 8,
                aspect: 0.4 + Math.random() * 0.5,
                color: COLORS[Math.floor(Math.random() * COLORS.length)],
                rotation: Math.random() * Math.PI * 2,
                rotationSpeed: (Math.random() - 0.5) * 0.25,
                tiltAngle: Math.random() * Math.PI * 2,
                tiltSpeed: 0.08 + Math.random() * 0.14,
                opacity: 1
            });
        }
    };

    // Wave 1: side cannons + center burst + top shower
    spawnBurst(width * 0.08, height * 0.72, -Math.PI / 3, 90, 0.9, 1.15);
    spawnBurst(width * 0.5, height * 0.4, -Math.PI / 2, 100, 1.4, 1.0);
    spawnBurst(width * 0.92, height * 0.72, (-2 * Math.PI) / 3, 90, 0.9, 1.15);
    spawnTopShower(80);

    const startTime = performance.now();
    const maxDurationMs = 5200;
    let frameId: number | null = null;
    let waveTimeout: any = null;
    let stopped = false;

    // Wave 2: follow-up celebratory burst
    waveTimeout = setTimeout(() => {
        if (stopped) {
            return;
        }
        spawnBurst(width * 0.2, height * 0.6, -Math.PI / 2.6, 75, 1.0, 1.05);
        spawnBurst(width * 0.8, height * 0.6, (-1.6 * Math.PI) / 2.6, 75, 1.0, 1.05);
        spawnTopShower(60);
    }, 400);

    const cleanup = () => {
        if (stopped) {
            return;
        }
        stopped = true;
        if (waveTimeout !== null) {
            clearTimeout(waveTimeout);
            waveTimeout = null;
        }
        if (frameId !== null) {
            cancelAnimationFrame(frameId);
            frameId = null;
        }
        window.removeEventListener('resize', resize);
        if (canvas.parentNode) {
            canvas.parentNode.removeChild(canvas);
        }
    };

    const tick = (now: number) => {
        if (stopped) {
            return;
        }
        const elapsed = now - startTime;
        const fadeFactor = elapsed > maxDurationMs - 1000 ? Math.max(0, (maxDurationMs - elapsed) / 1000) : 1;

        ctx.clearRect(0, 0, width, height);
        let alive = 0;

        for (const p of particles) {
            p.vx *= 0.985;
            p.vy = p.vy * 0.985 + 0.22;
            p.x += p.vx + Math.sin(p.tiltAngle) * 1.1;
            p.y += p.vy;
            p.rotation += p.rotationSpeed;
            p.tiltAngle += p.tiltSpeed;
            p.opacity = fadeFactor;

            if (p.y < height + 20 && p.opacity > 0.01) {
                alive++;
                ctx.save();
                ctx.globalAlpha = p.opacity;
                ctx.translate(p.x, p.y);
                ctx.rotate(p.rotation);
                ctx.fillStyle = p.color;
                ctx.fillRect(
                    -p.size / 2,
                    (-p.size * p.aspect * Math.cos(p.tiltAngle)) / 2,
                    p.size,
                    p.size * p.aspect * Math.cos(p.tiltAngle)
                );
                ctx.restore();
            }
        }

        if (alive > 0 && elapsed < maxDurationMs) {
            frameId = requestAnimationFrame(tick);
        } else {
            cleanup();
        }
    };

    frameId = requestAnimationFrame(tick);
    return cleanup;
}
