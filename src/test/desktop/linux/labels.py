"""Measures a screenshot of a label mode: a grid of boxes of one color, each with a label of two
letters."""
import time
from desktop import Failure, expect

bytes_per_pixel = 3
label_box_color = bytes.fromhex("2040A0")
# The keys of a label mode are symmetric capitals with flat tops and bottoms, and two of them make a
# label.
label_key_count = 6
label_letter_count = 2
# Between the green of the box color and the one of the letters.
label_ink_green = 160


def move_mouse_out_of_the_boxes(desktop, screen_size):
    """Some desktops draw the cursor into the screenshots. In the bottom right corner of the last
    screen, it is outside the screen and the boxes. The probe covers that screen. The size of a
    full screen window can be stale after a change of the scale."""
    scale = float(desktop.events("window-size")[-1][2])
    width, height = (size / scale for size in screen_size)
    x, y = desktop.move_physical_mouse_and_locate(5000, 5000)
    expect(x >= width - 2 and y >= height - 2, f"the mouse stops at {x},{y}")


def take_label_screenshot(desktop, grid_size, head=0):
    """Waits until two screenshots in a row show the same boxes. The labels can show a moment after
    the key of their mode, and Wayfire changes the last row of a screen whose logical size has a
    fraction at each frame."""
    end = time.monotonic() + 10
    last_boxes = None
    while time.monotonic() < end:
        width, pixels = desktop.take_screenshot(head)
        boxes = label_boxes(width, pixels, grid_size)
        box_pixels = [
            pixels[
                bytes_per_pixel * (y * width + left - 1) : bytes_per_pixel
                * (y * width + right + 2)
            ]
            for left, top, right, bottom in boxes
            for y in range(top - 1, bottom + 2)
        ]
        if boxes and (boxes, box_pixels) == last_boxes:
            return width, pixels
        last_boxes = boxes, box_pixels
        time.sleep(0.2)
    raise Failure("the label boxes do not show, or do not stop changing")


def label_boxes(width, pixels, grid_size):
    """The box in each cell of the grid, with its last column and row: no other pixel has its
    color."""
    height = len(pixels) // (bytes_per_pixel * width)
    cell_width, cell_height = width // grid_size[0], height // grid_size[1]
    boxes = []
    for cell_top in range(0, cell_height * grid_size[1], cell_height):
        for cell_left in range(0, cell_width * grid_size[0], cell_width):
            xs, ys = [], []
            for y in range(cell_top, cell_top + cell_height):
                start = bytes_per_pixel * (y * width + cell_left)
                row = pixels[start : start + bytes_per_pixel * cell_width]
                columns = [
                    x
                    for x in range(cell_width)
                    if row[bytes_per_pixel * x : bytes_per_pixel * (x + 1)] == label_box_color
                ]
                if columns:
                    xs += [cell_left + columns[0], cell_left + columns[-1]]
                    ys.append(y)
            if xs:
                boxes.append((min(xs), ys[0], max(xs), ys[-1]))
    return boxes


def label_problems(width, pixels, grid_size):
    def color(x, y):
        start = bytes_per_pixel * (y * width + x)
        return pixels[start : start + bytes_per_pixel]

    boxes = label_boxes(width, pixels, grid_size)
    problems = [] if len(boxes) == grid_size[0] * grid_size[1] else [
        f"{len(boxes)} boxes show"
    ]
    offsets_by_letter = {}
    letter_distances = set()
    for left, top, right, bottom in boxes:
        name = f"the box at {left},{top}"
        outside = [color(x, y) for x in range(left - 1, right + 2) for y in (top - 1, bottom + 1)]
        outside += [color(x, y) for x in (left - 1, right + 1) for y in range(top, bottom + 1)]
        edge = [color(x, y) for x in range(left, right + 1) for y in (top, bottom)]
        edge += [color(x, y) for x in (left, right) for y in range(top, bottom + 1)]
        if len(set(outside)) != 1 or set(edge) != {label_box_color}:
            problems.append(f"{name} has blended edges")
            continue
        ink = [
            (x, y)
            for y in range(top, bottom + 1)
            for x in range(left, right + 1)
            if color(x, y) != label_box_color
        ]
        if not ink:
            problems.append(f"{name} has no label")
            continue
        ink_columns = sorted({x for x, _ in ink})
        above = min(y for _, y in ink) - top
        below = bottom - max(y for _, y in ink)
        if abs(above - below) > 1:
            problems.append(f"{name} has {above} pixels above its label and {below} below")
        letters = []
        for x in ink_columns:
            if letters and x == letters[-1][1] + 1:
                letters[-1][1] = x
            else:
                letters.append([x, x])
        if len(letters) != label_letter_count:
            problems.append(f"{name} has {len(letters)} letters")
            continue
        # In a grid, each key is at the middle of its column, and the columns at the middle of the
        # box.
        centers = [(letter_left + letter_right) / 2 for letter_left, letter_right in letters]
        if abs(sum(centers) / len(centers) - (left + right) / 2) > 1:
            problems.append(f"the letters of {name} are centered at {centers}")
        letter_distances.add(centers[1] - centers[0])
        rows = []
        for index, (letter_left, letter_right) in enumerate(letters):
            ys = [y for x, y in ink if letter_left <= x <= letter_right]
            rows.append((min(ys) - top, max(ys) - top))
            image = b"".join(
                pixels[
                    bytes_per_pixel * (y * width + letter_left) : bytes_per_pixel
                    * (y * width + letter_right + 1)
                ]
                for y in range(min(ys), max(ys) + 1)
            )
            offsets_by_letter.setdefault((index, letter_right - letter_left + 1, image), set()).add(
                (letter_left - left, min(ys) - top)
            )
        if len(set(rows)) != 1:
            problems.append(f"the letters of {name} span the rows {rows}")
    if letter_distances and max(letter_distances) - min(letter_distances) > 1:
        problems.append(f"the letters of the boxes are {sorted(letter_distances)} pixels apart")
    images_by_shape = {}
    for (index, letter_width, image), offsets in offsets_by_letter.items():
        if len(offsets) > 1:
            problems.append(f"a letter of column {index} is at {sorted(offsets)} in its boxes")
        shape = bytes(
            image[i + 1] > label_ink_green for i in range(0, len(image), bytes_per_pixel)
        )
        images_by_shape.setdefault((index, letter_width, shape), []).append(image)
    for (index, _, _), images in images_by_shape.items():
        if len(images) > 1:
            problems.append(f"a letter of column {index} is drawn in {len(images)} ways")
    for index in range(label_letter_count):
        shape_count = sum(key[0] == index for key in images_by_shape)
        if shape_count > label_key_count:
            problems.append(f"column {index} has {shape_count} letters for {label_key_count} keys")
    return problems
