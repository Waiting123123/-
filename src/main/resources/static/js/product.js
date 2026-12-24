const mainPhoto = document.querySelector('#productImage');
const thumbnails = document.querySelectorAll('.product-thumbs .thumb-btn');
for (const button of thumbnails) {
  button.addEventListener('click', () => {
    const photo = button.querySelector('img');
    mainPhoto.src = photo.src;
    mainPhoto.alt = photo.alt;
    for (const other of thumbnails) {
      other.classList.toggle('is-active', other === button);
      other.setAttribute('aria-pressed', String(other === button));
    }
  });
}

const quantity = document.querySelector('#qty');
if (quantity) {
  const minus = document.querySelector('#qtyMinus');
  const plus = document.querySelector('#qtyPlus');
  const limit = Number(quantity.max);

  function update(delta = 0) {
    const current = /^\d+$/.test(quantity.value) ? Number(quantity.value) : 1;
    const value = Math.min(limit, Math.max(1, current + delta));
    quantity.value = String(value);
    minus.disabled = value === 1;
    plus.disabled = value === limit;
  }

  quantity.addEventListener('input', () => {
    if (quantity.value !== '') update();
  });
  quantity.addEventListener('change', () => update());
  quantity.addEventListener('blur', () => update());
  minus.addEventListener('click', () => update(-1));
  plus.addEventListener('click', () => update(1));
  update();
}
