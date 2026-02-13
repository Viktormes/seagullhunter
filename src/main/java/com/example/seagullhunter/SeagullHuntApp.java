package com.example.seagullhunter;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class SeagullHuntApp extends Application {

    // ---------- Config ----------
    private static final double SPAWN_EVERY_SEC = 0.65;
    private static final int MAX_GULLS = 12;

    private static final double GULL_SIZE_MIN = 16;
    private static final double GULL_SIZE_MAX = 42;

    private static final double GULL_SPEED_MIN = 0.8;
    private static final double GULL_SPEED_MAX = 2.6;

    private static final double HIT_RADIUS_MULT = 0.75;
    private static final int POINTS_PER_KILL = 1;

    // ---------- State ----------
    private enum GameState { MENU, PLAYING }
    private GameState state = GameState.MENU;

    private final List<Gull> gulls = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();

    private double mouseX = 400, mouseY = 300;

    private int score = 0;
    private int shots = 0;
    private int hits = 0;

    private double[] skylineX, skylineW, skylineH;
    private boolean[][] karlaWindows; // Added to store window states
    private boolean skylineReady = false;

    private double spawnTimer = 0;

    private double shakeTimer = 0;
    private double bonusMessageTimer = 0; // Timer for the "Ola-la" message
    private double bangTimer = 0;
    private double bangX, bangY;

    private boolean megaTriggered = false;
    private String bonusMessageText = "Ola - la 10 points!";

    // ---------- JavaFX ----------
    private Canvas canvas;
    private GraphicsContext g;

    @Override
    public void start(Stage stage) {
        canvas = new Canvas(900, 600);
        g = canvas.getGraphicsContext2D();

        var root = new StackPane(canvas);
        var scene = new Scene(root, 900, 600);

        // Bind canvas size to stackpane size so it fills the window
        canvas.widthProperty().bind(root.widthProperty());
        canvas.heightProperty().bind(root.heightProperty());

        // Hide system cursor; we draw our own crosshair
        scene.setCursor(Cursor.NONE);

        // Track mouse
        scene.setOnMouseMoved(e -> { mouseX = e.getX(); mouseY = e.getY(); });
        scene.setOnMouseDragged(e -> { mouseX = e.getX(); mouseY = e.getY(); });

        // Click handling
        scene.setOnMousePressed(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;

            if (state == GameState.MENU) {
                startGame();
            } else {
                shoot(mouseX, mouseY);
            }
        });

        // Keyboard handling
        scene.setOnKeyPressed(e -> {
            if (state == GameState.MENU) {
                if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) {
                    startGame();
                }
            } else {
                if (e.getCode() == KeyCode.ESCAPE) {
                    goToMenu();
                }
            }
        });

        root.widthProperty().addListener((obs, oldV, newV) -> {
            skylineReady = false;
        });
        root.heightProperty().addListener((obs, oldV, newV) -> {
            skylineReady = false;
        });

        stage.setTitle("Seagull Hunter (Java 21 + JavaFX)");
        stage.setScene(scene);
        
        // Start maximized in windowed mode
        stage.setMaximized(true);
        
        stage.show();

        // Game loop
        AnimationTimer timer = new AnimationTimer() {
            long last = -1;

            @Override
            public void handle(long now) {
                if (last < 0) {
                    last = now;
                    return;
                }
                double dt = (now - last) / 1_000_000_000.0;
                last = now;

                if (state == GameState.PLAYING) {
                    update(dt);
                }
                render();
            }
        };
        timer.start();
    }

    // ---------- Transitions ----------
    private void startGame() {
        resetGame();
        state = GameState.PLAYING;
    }

    private void goToMenu() {
        state = GameState.MENU;
        // Keep it clean when returning
        gulls.clear();
        particles.clear();
    }

    private void resetGame() {
        gulls.clear();
        particles.clear();
        score = 0;
        shots = 0;
        hits = 0;
        spawnTimer = 0;
        megaTriggered = false;
        bonusMessageText = "Ola - la 10 points!";
    }

    // ---------- Game logic ----------
    private void update(double dt) {
        spawnTimer += dt;
        if (spawnTimer >= SPAWN_EVERY_SEC) {
            spawnTimer = 0;
            spawnGullIfPossible();
        }

        if (shakeTimer > 0) shakeTimer -= dt;
        if (bangTimer > 0) bangTimer -= dt;
        if (bonusMessageTimer > 0) bonusMessageTimer -= dt;

        // Update gulls
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        double floorY = h * 0.75; // The sea level

        for (Iterator<Gull> it = gulls.iterator(); it.hasNext(); ) {
            Gull gull = it.next();

            if (gull.alive) {
                gull.bobPhase += gull.bobSpeed * dt;
                gull.x += gull.vx;
            } else if (!gull.landed) {
                    // Falling logic
                    gull.vy += 25.0 * dt; // Gravity
                    gull.y += gull.vy;
                    gull.x += gull.vx * 0.5;

                    double currentFloor = floorY - gull.size * 0.2;

                    // Check collisions with other gulls that have already landed
                    for (Gull other : gulls) {
                        if (other != gull && other.landed) {
                            // If horizontally overlapping
                            double distH = Math.abs(gull.x - other.x);
                            if (distH < (gull.size + other.size) * 0.5) {
                                // If falling onto the top of this gull
                                double surfaceY = other.y - other.size * 0.3; 
                                if (gull.y > surfaceY - 10 && gull.y < surfaceY + 10) {
                                    currentFloor = surfaceY;
                                    break;
                                }
                            }
                        }
                    }

                    if (gull.y >= currentFloor) {
                        gull.y = currentFloor;
                        gull.vx = 0;
                        gull.vy = 0;
                        gull.landed = true;
                    }
                }

            // Remove only if off-screen AND alive (so dead ones stay)
            boolean off = gull.vx > 0
                    ? gull.x > w + gull.size * 3
                    : gull.x < -gull.size * 3;

            if (off && gull.alive) {
                it.remove();
            }
        }

        // Update particles
        for (Iterator<Particle> it = particles.iterator(); it.hasNext(); ) {
            Particle p = it.next();
            p.x += p.vx;
            p.y += p.vy;
            
            if (p.isRed) {
                p.vy += 0.15; // Gravity for blood
            }

            p.vx *= 0.94;
            p.vy *= 0.94;
            p.life -= 1;
            if (p.life <= 0) it.remove();
        }
    }

        private void spawnGullIfPossible() {
            long aliveCount = gulls.stream().filter(g -> g.alive).count();
            if (aliveCount >= MAX_GULLS) return;

            boolean fromLeft = rndBool();
        double size = rnd(GULL_SIZE_MIN, GULL_SIZE_MAX);
        double y = rnd(60, canvas.getHeight() * 0.55);

        double x = fromLeft ? -size * 2 : canvas.getWidth() + size * 2;
        double speed = rnd(GULL_SPEED_MIN, GULL_SPEED_MAX) * (fromLeft ? 1 : -1);

        gulls.add(new Gull(x, y, size, speed, rnd(0, Math.PI * 2), rnd(0.8, 2.2)));
    }

    private void shoot(double x, double y) {
        shots++;
        shakeTimer = 0.15; // Trigger shake
        bangTimer = 0.05;  // Trigger muzzle flash
        bangX = x;
        bangY = y;

        int hitIndex = -1;
        double bestDist = Double.POSITIVE_INFINITY;

        for (int i = 0; i < gulls.size(); i++) {
            Gull gull = gulls.get(i);
            if (!gull.alive) continue;

            double dx = x - gull.x;
            double dy = y - gull.y;
            double dist = Math.hypot(dx, dy);

            double hitRadius = gull.size * HIT_RADIUS_MULT;
            if (dist <= hitRadius && dist < bestDist) {
                bestDist = dist;
                hitIndex = i;
            }
        }

        if (hitIndex >= 0) {
            Gull gull = gulls.get(hitIndex);
            gull.alive = false;
            hits++;
            score += POINTS_PER_KILL;


            // Trigger the special 10-point message
            if (score == 10) {
                bonusMessageText = "Ola - la 10 points!";
                bonusMessageTimer = 3.0; // Show for 3 seconds
            }

            // 25-kill mega event
            if (!megaTriggered && score >= 25) {
                megaTriggered = true;
                bonusMessageText = "Ola - la 25 points!";
                bonusMessageTimer = 3.0; // Same as 10-kill message
                explodeAllAliveGulls();
            }

            addHitEffect(gull.x, gull.y, true);
        } else {
            addHitEffect(x, y, false);
        }
    }
    private void explodeAllAliveGulls() {
        for (Gull gull : gulls) {
            if (!gull.alive) continue;

            gull.alive = false;
            hits++;
            score += POINTS_PER_KILL;

            addHitEffect(gull.x, gull.y, true);
        }
    }

    private void addHitEffect(double x, double y, boolean isKill) {
        int count = isKill ? 40 : 5; // Way more blood!
        for (int i = 0; i < count; i++) {
            double speedMult = isKill ? rnd(1.0, 5.0) : 2.2;
            particles.add(new Particle(
                    x, y,
                    rnd(-speedMult, speedMult),
                    rnd(-speedMult, speedMult),
                    (int) rnd(15, 35),
                    isKill
            ));
        }
    }

    // ---------- Rendering ----------
    private void render() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();

        g.save();
        if (shakeTimer > 0) {
            g.translate(rnd(-5, 5), rnd(-5, 5));
        }

        // Background
        drawBackground(w, h);

        if (state == GameState.MENU) {
            drawMenu(w, h);
            // Crosshair still visible
            drawCrosshair(mouseX, mouseY);
            return;
        }

        // PLAYING
        for (Gull gull : gulls) {
            drawGull(gull);
        }

        drawParticles();

        if (bangTimer > 0) {
            g.setFill(Color.rgb(255, 255, 200, 0.8));
            g.fillOval(bangX - 20, bangY - 20, 40, 40);
        }

        drawCrosshair(mouseX, mouseY);
        drawHUD();

        if (bonusMessageTimer > 0) {
            drawBonusMessage(w, h);
        }

        g.restore();
    }

    private void drawBonusMessage(double w, double h) {
        g.save();
        // Subtle "pop" animation using the timer
        double scale = 1.0 + Math.sin(bonusMessageTimer * 5) * 0.1;
        double alpha = Math.min(1.0, bonusMessageTimer);

        g.translate(w / 2, h / 3);
        g.scale(scale, scale);
        drawBeardedDudeWithRifle(w / 2 - 450, h / 3 + 120, 450 * scale);

        g.setFill(Color.GOLD);
        g.setStroke(Color.BLACK);
        g.setLineWidth(2);
        g.setFont(Font.font("Verdana", FontWeight.EXTRA_BOLD, 50));
        g.setTextAlign(TextAlignment.CENTER);

        g.setGlobalAlpha(alpha);
        g.fillText(bonusMessageText, 0, 0);
        g.strokeText(bonusMessageText, 0, 0);
        g.restore();
    }

    private void drawBackground(double w, double h) {
        // SKY
        g.setFill(Color.web("#87c7ff"));
        g.fillRect(0, 0, w, h);

        // CLOUDS (behind buildings)
        g.setFill(Color.rgb(255, 255, 255, 0.55));
        cloud(w * 0.20, h * 0.18, 70);
        cloud(w * 0.62, h * 0.14, 85);
        cloud(w * 0.78, h * 0.24, 60);

        drawKarlatornet(w, h);
        drawEriksbergCrane(w, h);

        // 👇 ADD THIS LINE
        drawRooftopsSilhouette(w, h);

        // SEA / WATER (in front)
        g.setFill(Color.web("#6bb7e6"));
        g.fillRect(0, h * 0.75, w, h * 0.25);
    }

    private void cloud(double cx, double cy, double r) {
        g.fillOval(cx - r, cy - r * 0.6, r * 1.2, r * 0.9);
        g.fillOval(cx - r * 0.3, cy - r * 0.8, r * 1.4, r * 1.0);
        g.fillOval(cx + r * 0.4, cy - r * 0.6, r * 1.1, r * 0.85);
    }

    private void drawKarlatornet(double w, double h) {
        ensureSkyline(w, h); // Make sure data is ready
        double horizon = h * 0.72;
        double tx = w * 0.15; // Positioned on the left
        double towerW = 45;
        double towerH = h * 0.55; // Very tall!

        // Main tower body
        g.setFill(Color.rgb(40, 60, 80, 0.9));
        g.fillRect(tx, horizon - towerH, towerW, towerH);

        // The "Twist" / detail lines
        g.setStroke(Color.rgb(200, 220, 255, 0.3));
        g.setLineWidth(2);
        for (int i = 0; i < 10; i++) {
            double ly = horizon - (towerH * (i / 10.0));
            g.strokeLine(tx, ly, tx + towerW, ly - 10);
        }

        // Window glow (using pre-generated states)
        g.setFill(Color.rgb(255, 255, 255, 0.15));
        for (int row = 0; row < 20; row++) {
            for (int col = 0; col < 3; col++) {
                if (karlaWindows[row][col]) {
                    g.fillRect(tx + 5 + (col * 12), horizon - towerH + 10 + (row * 15), 6, 8);
                }
            }
        }
        
        // Antenna/Tip
        g.setStroke(Color.rgb(30, 30, 30, 0.8));
        g.strokeLine(tx + towerW / 2, horizon - towerH, tx + towerW / 2, horizon - towerH - 20);
    }

    private void drawEriksbergCrane(double w, double h) {
        double horizon = h * 0.72;
        double cx = w * 0.70; // Positioned on the right
        double craneH = 180;
        double craneW = 220;
        
        Color craneColor = Color.web("#e65c00"); // Iconic Eriksberg Orange/Red

        g.setStroke(craneColor);
        g.setLineWidth(6);

        // Main vertical legs (the big "A" frame style)
        g.strokeLine(cx, horizon, cx + 20, horizon - craneH);
        g.strokeLine(cx + 60, horizon, cx + 40, horizon - craneH);
        
        // The massive horizontal beam
        g.setLineWidth(14);
        g.strokeLine(cx - 40, horizon - craneH, cx + craneW, horizon - craneH);
        
        // Diagonal supports (The "lattice" look)
        g.setLineWidth(3);
        for (int i = 0; i < 6; i++) {
            double lx = cx + (i * 35);
            g.strokeLine(lx, horizon - craneH, lx - 15, horizon - craneH + 20);
        }

        // The "ERIKSBERG" text box (simplified)
        g.setFill(craneColor);
        g.fillRect(cx + 80, horizon - craneH - 5, 80, 25);
        g.setFill(Color.WHITE);
        g.setFont(Font.font("Arial", FontWeight.BOLD, 12));
        g.fillText("ERIKSBERG", cx + 120, horizon - craneH + 12);
    }

    private void ensureSkyline(double w, double h) {
        if (skylineReady) return;

        // Generate windows for Karlatornet (20 rows, 3 columns)
        karlaWindows = new boolean[20][3];
        for (int r = 0; r < 20; r++) {
            for (int c = 0; c < 3; c++) {
                karlaWindows[r][c] = rndBool();
            }
        }

        double horizon = h * 0.72;

        var xs = new java.util.ArrayList<Double>();
        var ws = new java.util.ArrayList<Double>();
        var hs = new java.util.ArrayList<Double>();

        double x = 0;
        while (x < w + 140) {
            double bw = rnd(50, 140);
            double bh = rnd(30, 120);

            xs.add(x);
            ws.add(bw);
            hs.add(bh);

            x += bw * rnd(0.6, 0.9);
        }

        skylineX = xs.stream().mapToDouble(Double::doubleValue).toArray();
        skylineW = ws.stream().mapToDouble(Double::doubleValue).toArray();
        skylineH = hs.stream().mapToDouble(Double::doubleValue).toArray();

        skylineReady = true;
    }

    private void drawRooftopsSilhouette(double w, double h) {
        ensureSkyline(w, h);

        double horizon = h * 0.72;

        // haze
        g.setFill(Color.rgb(255, 255, 255, 0.12));
        g.fillRect(0, horizon - 60, w, 70);

        // buildings
        g.setFill(Color.rgb(20, 30, 45, 0.75));
        for (int i = 0; i < skylineX.length; i++) {
            double x = skylineX[i];
            double bw = skylineW[i];
            double bh = skylineH[i];

            g.fillRect(x, horizon - bh, bw, bh);

            // optional roof triangle (stable decision)
            if ((i % 2) == 0) {
                g.fillPolygon(
                        new double[]{x, x + bw / 2, x + bw},
                        new double[]{horizon - bh, horizon - bh - 22, horizon - bh},
                        3
                );
            }
        }

        // crane hint
        g.setStroke(Color.rgb(220, 240, 255, 0.35));
        g.setLineWidth(4);
        double cx = w * 0.78;
        g.strokeLine(cx, horizon, cx, horizon - 120);
        g.strokeLine(cx, horizon - 120, cx + 90, horizon - 150);
        g.strokeLine(cx + 90, horizon - 150, cx + 90, horizon - 130);
    }



    private void drawMenu(double w, double h) {
        // Slight dark overlay to focus the menu
        g.setFill(Color.rgb(0, 0, 0, 0.80));
        g.fillRect(0, 0, w, h);

        // Big title
        g.setFill(Color.WHITE);
        g.setFont(Font.font(48));
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.TOP);
        g.fillText("OLA THE SEAGULL HUNTER", w * 0.62, h * 0.18);

        // Subtitle / instructions
        g.setFont(Font.font(18));
        String msg =
                "Click to start\n" +
                        "Aim with mouse • Left click to shoot\n" +
                        "ESC to return to menu";
        g.fillText(msg, w * 0.62, h * 0.30);

        // “Start button” box (visual only; click anywhere starts)
        double bx = w * 0.62 - 140;
        double by = h * 0.44;
        double bw = 280;
        double bh = 64;

        g.setFill(Color.rgb(0, 0, 0, 0.35));
        g.fillRoundRect(bx, by, bw, bh, 18, 18);

        g.setStroke(Color.rgb(255, 255, 255, 0.55));
        g.setLineWidth(2);
        g.strokeRoundRect(bx, by, bw, bh, 18, 18);

        g.setFill(Color.WHITE);
        g.setFont(Font.font(24));
        g.setTextBaseline(VPos.CENTER);
        g.fillText("CLICK TO START", w * 0.62, by + bh / 2);

        // Draw the bearded dude with rifle (primitive vector art)
        drawBeardedDudeWithRifle(w * 0.22, h * 0.62, Math.min(w, h) * 0.55);

        // Small footer
        g.setFont(Font.font(12));
        g.setFill(Color.rgb(255, 255, 255, 0.85));
        g.setTextBaseline(VPos.BOTTOM);
        g.fillText("Primitive art • JavaFX Canvas", w * 0.62, h - 14);
    }


    private void drawBeardedDudeWithRifle(double ax, double ay, double scale) {
        // Normalize scale into a friendlier factor
        double s = scale / 600.0;
        s = clamp(s, 0.65, 1.25);

        // Colors
        Color outline = Color.rgb(20, 20, 20, 0.85);
        Color skin = Color.web("#f2c9a0");
        Color beard = Color.web("#3b2b22");
        Color shirt = Color.web("#2d3a4a");
        Color pants = Color.web("#243042");
        Color rifle = Color.web("#6b4a2b");
        Color metal = Color.web("#3c3c3c");

        g.save();
        g.translate(ax, ay);

        // Legs
        g.setStroke(outline);
        g.setLineWidth(5 * s);
        g.setLineCap(javafx.scene.shape.StrokeLineCap.ROUND);

        // Pants blocks
        g.setFill(pants);
        g.fillRoundRect(-35 * s, -70 * s, 30 * s, 65 * s, 10 * s, 10 * s);
        g.fillRoundRect(5 * s, -70 * s, 30 * s, 65 * s, 10 * s, 10 * s);

        // Shoes
        g.setFill(Color.web("#1a1a1a"));
        g.fillRoundRect(-45 * s, -10 * s, 45 * s, 16 * s, 10 * s, 10 * s);
        g.fillRoundRect(0 * s, -10 * s, 45 * s, 16 * s, 10 * s, 10 * s);

        // Torso
        g.setFill(shirt);
        g.fillRoundRect(-55 * s, -160 * s, 110 * s, 95 * s, 20 * s, 20 * s);

        // Arms (simple)
        g.setFill(shirt.darker());
        // Back arm
        g.fillRoundRect(-70 * s, -150 * s, 40 * s, 22 * s, 12 * s, 12 * s);
        // Front arm extended to hold rifle
        g.fillRoundRect(-20 * s, -145 * s, 85 * s, 22 * s, 12 * s, 12 * s);

        // Hands
        g.setFill(skin);
        g.fillOval(58 * s, -148 * s, 22 * s, 22 * s);
        g.fillOval(-80 * s, -152 * s, 22 * s, 22 * s);

        // Head
        g.setFill(skin);
        g.fillOval(-40 * s, -240 * s, 80 * s, 80 * s);


        // Eyes
        g.setFill(Color.web("#111111"));
        g.fillOval(-18 * s, -214 * s, 8 * s, 8 * s);
        g.fillOval(10 * s, -214 * s, 8 * s, 8 * s);

        // Beard (big)
        g.setFill(beard);
        g.fillRoundRect(-38 * s, -210 * s, 76 * s, 55 * s, 22 * s, 22 * s);
        // Beard cutout to show mouth area slightly
        g.setFill(skin);
        g.fillOval(-12 * s, -195 * s, 24 * s, 14 * s);

        // Nose
        g.setFill(Color.rgb(0, 0, 0, 0.18));
        g.fillOval(-2 * s, -206 * s, 8 * s, 12 * s);

        // Rifle (simple wood + metal)
        // Body
        g.setFill(rifle);
        g.fillRoundRect(10 * s, -165 * s, 190 * s, 16 * s, 10 * s, 10 * s);
        // Stock
        g.fillRoundRect(-10 * s, -170 * s, 40 * s, 30 * s, 12 * s, 12 * s);
        // Barrel (metal)
        g.setFill(metal);
        g.fillRoundRect(120 * s, -168 * s, 95 * s, 10 * s, 8 * s, 8 * s);
        // Sight nub
        g.fillRect(165 * s, -176 * s, 8 * s, 10 * s);
        // Trigger guard
        g.setStroke(metal);
        g.setLineWidth(3 * s);
        g.strokeOval(70 * s, -150 * s, 18 * s, 12 * s);

        // Outline head/torso a bit
        g.setStroke(outline);
        g.setLineWidth(3 * s);
        g.strokeOval(-40 * s, -240 * s, 80 * s, 80 * s);
        g.strokeRoundRect(-55 * s, -160 * s, 110 * s, 95 * s, 20 * s, 20 * s);

        g.restore();
    }

    private void drawGull(Gull gull) {
        double bob = gull.alive ? Math.sin(gull.bobPhase) * (gull.size * 0.12) : 0;

        g.save();
        g.translate(gull.x, gull.y + bob);

        if (!gull.alive) {
            g.rotate(gull.vx > 0 ? 160 : -160); // Flip 'em over!
        }

        double s = gull.size;
        g.setStroke(Color.rgb(20, 20, 20, 0.85));
        g.setLineWidth(Math.max(2, s * 0.10));

        // "M" shape
        g.strokeLine(-s, 0, -s * 0.35, -s * 0.45);
        g.strokeLine(-s * 0.35, -s * 0.45, 0, 0);
        g.strokeLine(0, 0, s * 0.35, -s * 0.45);
        g.strokeLine(s * 0.35, -s * 0.45, s, 0);

        g.restore();
    }

    private void drawParticles() {
        for (Particle p : particles) {
            double a = clamp(p.life / 35.0, 0, 1);
            if (p.isRed) {
                g.setFill(Color.rgb(150, 0, 0, a)); // Darker, thicker blood
                double size = rnd(2, 6); // Splatter variation
                g.fillOval(p.x, p.y, size, size);
            } else {
                g.setFill(Color.rgb(200, 200, 200, a * 0.5));
                g.fillRect(p.x, p.y, 4, 4);
            }
        }
    }

    private void drawCrosshair(double x, double y) {
        g.save();
        g.translate(x, y);

        g.setStroke(Color.rgb(0, 0, 0, 0.75));
        g.setLineWidth(2);

        double r = 10;
        g.strokeOval(-r, -r, r * 2, r * 2);

        g.strokeLine(-16, 0, -6, 0);
        g.strokeLine(16, 0, 6, 0);
        g.strokeLine(0, -16, 0, -6);
        g.strokeLine(0, 16, 0, 6);

        g.setFill(Color.rgb(255, 255, 255, 0.9));
        g.fillOval(-2, -2, 4, 4);

        g.restore();
    }

    private void drawHUD() {
        int acc = shots > 0 ? (int) Math.round((hits * 100.0) / shots) : 0;

        String hud = "Score: " + score +
                "\nShots: " + shots +
                "\nHits: " + hits +
                "\nAccuracy: " + acc + "%" +
                "\n(ESC: Menu)";

        g.setFill(Color.rgb(0, 0, 0, 0.35));
        g.fillRoundRect(12, 12, 190, 110, 14, 14);

        g.setFill(Color.WHITE);
        g.setFont(Font.font(14));
        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.TOP);
        g.fillText(hud, 22, 20);
    }

    // ---------- Utilities ----------
    private static double rnd(double a, double b) {
        return ThreadLocalRandom.current().nextDouble(a, b);
    }
    private static boolean rndBool() {
        return ThreadLocalRandom.current().nextBoolean();
    }
    private static double clamp(double v, double a, double b) {
        return Math.max(a, Math.min(b, v));
    }

    // ---------- Data ----------
    private static final class Gull {
        double x, y;
        double size;
        double vx, vy = 0; // Added vy for falling
        double bobPhase;
        double bobSpeed;
        boolean alive = true;
        boolean landed = false;
        double deadTimer = 0;

        Gull(double x, double y, double size, double vx, double bobPhase, double bobSpeed) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.vx = vx;
            this.bobPhase = bobPhase;
            this.bobSpeed = bobPhase;
            this.bobSpeed = bobSpeed;
        }
    }

    private static final class Particle {
        double x, y;
        double vx, vy;
        int life;
        boolean isRed;

        Particle(double x, double y, double vx, double vy, int life, boolean isRed) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.life = life;
            this.isRed = isRed;
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
