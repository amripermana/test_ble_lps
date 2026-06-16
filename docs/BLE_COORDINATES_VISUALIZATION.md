# BLE Coordinates Visualization Feature

## Overview

The BLE Coordinates Visualization feature adds a real-time coordinate visualization screen to the BLE LPS (Local Positioning System) application. This feature displays the latest (x,y) coordinate received from a BLE device on an interactive, scrollable/zoomable meter-grid background, represented by a red dot. A tracking line connects previous positions to show movement history. Users can tap the dot to toggle a tooltip, and use a reset button to clear the tracking path.

## Feature Summary

- **Navigation**: A Floating Action Button (FAB) at the bottom-right corner of the main screen navigates to the coordinates visualization screen
- **Grid Background**: The visualization screen displays a scrollable/zoomable infinite grid where each grid square represents 1 meter
- **Axis Labels**: Integer numbers are displayed along the x-axis (top) and y-axis (left) for easy coordinate reference
- **Coordinate System**: Origin (0,0) is positioned at the top-left of the screen, with X-axis positive to the right and Y-axis positive downward
- **Position Indicator**: A single red dot (6dp radius) representing the latest BLE coordinate
- **Tracking Line**: Blue line connecting previous coordinate positions (open path, does not loop back to start)
- **Tap Tooltip**: Tapping the dot toggles a tooltip showing the current (x, y) coordinates
- **Reset Track**: A mini FAB clears the tracking line history while keeping the current position visible

## Technical Architecture

### Components

#### 1. CoordinateStore (Singleton)
**File**: `app/src/main/java/com/de/test_ble_lps/CoordinateStore.kt`

A Kotlin `object` singleton that acts as the shared state for coordinate data between the BLE receiver and the visualization screen. Stores only the latest coordinate plus a history list for the tracking line.

**Key Properties:**
- `x: Float` - Latest x coordinate (volatile)
- `y: Float` - Latest y coordinate (volatile)
- `hasFix: Boolean` - Whether any valid coordinates have been received
- `history: MutableList<Pair<Float, Float>>` - History of all received coordinates (max 500 entries)

**Key Methods:**
- `update(nx: Float, ny: Float)` - Updates current position, appends to history, notifies observers on main thread
- `clearHistory()` - Clears the tracking history only (keeps current position)
- `clear()` - Resets all state and notifies observers
- `register(listener: (Float, Float) -> Unit)` - Adds a listener for coordinate updates
- `unregister(listener: (Float, Float) -> Unit)` - Removes a listener

**Thread Safety:**
- Uses `@Volatile` for current coordinates to ensure visibility across threads
- History is appended from BLE callback thread (safe for `mutableListOf` with single writer)
- Observers are always invoked on the main thread via `Handler(Looper.getMainLooper())`

#### 2. GridMapView (Custom View)
**File**: `app/src/main/java/com/de/test_ble_lps/GridMapView.kt`

A custom `View` that renders the interactive meter-grid with pan/zoom capabilities, axis labels, a single red dot indicator, tracking line, and tap-to-toggle tooltip.

**State:**
- `scale: Float` - Pixels per meter (default: 100 * density)
- `panX: Float`, `panY: Float` - Screen-space offset of the world origin
- `currentX: Float`, `currentY: Float` - Latest coordinate position
- `history: List<Pair<Float, Float>>` - Previous coordinate positions for tracking line
- `hasFix: Boolean` - Whether a valid position has been received
- `showTooltip: Boolean` - Whether the tooltip is currently visible
- `dotRadius: Float` - 6dp * density
- `hitRadius: Float` - 20dp * density (touch target area for taps)

**World-to-Screen Transform:**
```
screenX(coordX) = panX + coordX * scale
screenY(coordY) = panY + coordY * scale
```

**Rendering (`onDraw`):**
- **Major Gridlines**: Gray lines at integer meter boundaries (1m intervals)
- **Minor Gridlines**: Lighter gray lines at 0.5m intervals (only visible when zoomed in, `scale >= 160 * density`)
- **Origin Lines**: Darker lines at x=0 and y=0 for reference
- **Axis Labels**: Integer numbers drawn at each grid line along the x-axis (top) and y-axis (left), skipping 0 to avoid overlap with origin lines
- **Tracking Line**: Blue line (2dp stroke) connecting consecutive history positions, with small blue dots at each history point
- **Position Dot**: Red filled circle (6dp radius) with black stroke at current position
- **Tap Tooltip**: Dark rounded-rect tooltip drawn above the dot showing `(x, y)` text (toggled on tap)

**Gesture Handling:**
- **Single-finger drag**: Pans the grid by modifying `panX`/`panY`
- **Pinch-to-zoom**: Scales the grid around the focal point, maintaining the world coordinate under the fingers
- **Single tap on dot**: Toggles the tooltip on/off
- **Single tap elsewhere**: Dismisses the tooltip

**Scale Clamping:**
- Minimum: 20 * density px/m
- Maximum: 1000 * density px/m

#### 3. CoordinatesActivity (Visualization Screen)
**File**: `app/src/main/java/com/de/test_ble_lps/CoordinatesActivity.kt`

The activity that hosts the grid visualization, coordinate label, and reset button.

**Lifecycle:**
- `onCreate`: Initializes the `GridMapView`, `TextView`, and reset FAB
- `onStart`: Registers with `CoordinateStore` to receive live updates
- `onStop`: Unregisters from `CoordinateStore`

**UI Elements:**
- **Coordinate Label**: Shows latest (x, y) in meters at the top-left corner; shows "x: -, y: -" when no fix
- **Reset FAB**: Bottom-right mini FAB that clears the tracking history via `CoordinateStore.clearHistory()`

#### 4. MainActivity Integration
**File**: `app/src/main/java/com/de/test_ble_lps/MainActivity.kt`

Modifications to the existing BLE scanning activity:
- Added FAB at bottom-right corner to navigate to `CoordinatesActivity`
- In `onCharacteristicChanged`, parses incoming BLE text data as "x,y" format and updates `CoordinateStore`
- Dummy test coordinates can be added directly via `CoordinateStore.update()`

**Data Flow:**
```
BLE Device → BLE GATT Callback → onCharacteristicChanged → Parse "x,y" → CoordinateStore.update()
                                                ↓
                               RecyclerView (existing data display)
                                                ↓
                               GridMapView (draws tracking line + current dot)
```

## Data Format

### BLE Data Input
The BLE device sends coordinate data as ASCII text in the format: `x,y`

**Examples:**
- `1.5,2.3` - Position at x=1.5m, y=2.3m
- `0,0` - Origin position
- `10.5,5.25` - Position at x=10.5m, y=5.25m

**Parsing:**
```kotlin
val parts = data.trim().split(",")
if (parts.size == 2) {
    val nx = parts[0].toFloatOrNull()
    val ny = parts[1].toFloatOrNull()
    if (nx != null && ny != null) CoordinateStore.update(nx, ny)
}
```

**Error Handling:**
- Non-coordinate data (e.g., status messages) is silently ignored
- Malformed data (non-numeric, wrong format) is silently ignored
- Previous tracking history remains when invalid data is received

## UI/UX Design

### Main Screen
- **FAB Position**: Bottom-right corner with 16dp margin
- **FAB Icon**: Map icon (`@android:drawable/ic_dialog_map`)
- **FAB Content Description**: "View map" (localizable)

### Visualization Screen
- **Background**: White
- **Gridlines**: Gray at 1m intervals, lighter gray at 0.5m intervals (when zoomed in)
- **Origin Lines**: Darker gray at x=0 and y=0
- **Axis Labels**: Dark gray integer numbers along the top (x-axis) and left (y-axis)
- **Tracking Line**: Blue stroke (2dp, 150 alpha) connecting history positions with small blue dots
- **Position Dot**: Red filled circle (6dp radius) with black stroke at current position
- **Tap Tooltip**: Dark rounded-rect (220 alpha) with white text, toggled on/off by tapping the dot
- **Coordinate Label**: White background with padding, positioned at top-left, shows latest coordinate
- **Reset Button**: Mini FAB at bottom-right, clears tracking history

### Interactions
- **Pan**: Single-finger drag
- **Zoom**: Pinch gesture
- **Tap dot**: Toggles tooltip showing `(x, y)` coordinates
- **Tap reset FAB**: Clears the tracking line history
- **Back**: System back button returns to main screen

## Build & Dependencies

### New Dependencies
None required. Uses existing project dependencies:
- `androidx.appcompat` (for `AppCompatActivity`)
- `androidx.constraintlayout` (for `ConstraintLayout`)
- `com.google.android.material` (for `FloatingActionButton`)

### Build
```bash
./gradlew assembleDebug
```

## Verification Checklist

1. **Main Screen**:
   - RecyclerView still streams BLE data
   - FAB visible in bottom-right corner
   - Tapping FAB opens coordinates screen

2. **Map Screen**:
   - Visible gray gridlines 1m apart with integer labels along axes
   - Darker origin lines at x=0 and y=0
   - (0,0) at top-left of view
   - Pan with one finger
   - Pinch to zoom
   - Both gestures feel smooth

3. **Position Display**:
   - Single red dot (6dp radius) at current coordinate
   - Dot updates position when new BLE data arrives
   - Tracking line (blue) connects previous positions
   - Tracking line is an open path (does not close to first position)

4. **Tap Tooltip**:
   - Tapping the dot toggles tooltip showing `(x, y)` coordinates
   - Tapping elsewhere dismisses the tooltip
   - Tooltip is a dark rounded-rect above the dot

5. **Reset Track**:
   - Mini FAB visible at bottom-right
   - Tapping clears all tracking history
   - Current position dot remains visible after reset
   - New coordinates start a fresh tracking path

6. **Robustness**:
   - Malformed data (e.g., "hello") doesn't crash app
   - Previous tracking history remains when invalid data is received

7. **Back Navigation**:
   - System back button from map screen returns to BLE terminal screen with existing list/scroll state intact
