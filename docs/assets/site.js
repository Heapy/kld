const modes = document.querySelectorAll('[data-id]')
const copy = document.querySelector('.copy')
let reset
for (const tab of modes) {
  tab.addEventListener('click', () => {
    for (const other of modes) {
      other.setAttribute('aria-pressed', other === tab)
      document.getElementById(other.dataset.id).hidden = other !== tab
    }
    copy.textContent = 'Copy'
  })
}
copy?.addEventListener('click', async () => {
  const block = document.querySelector('.editor pre:not([hidden])')
  try {
    await navigator.clipboard.writeText(block.textContent)
    copy.textContent = 'Copied'
  } catch {
    const range = document.createRange()
    range.selectNodeContents(block)
    window.getSelection().removeAllRanges()
    window.getSelection().addRange(range)
    copy.textContent = 'Selected'
  }
  clearTimeout(reset)
  reset = setTimeout(() => { copy.textContent = 'Copy' }, 1800)
})
const links = document.querySelectorAll('aside a')
if (links.length) {
  function mark() {
    let current = links[0]
    for (const a of links) {
      if (document.querySelector(a.hash).getBoundingClientRect().top <= 90) current = a
      a.removeAttribute('aria-current')
    }
    current.setAttribute('aria-current', 'location')
  }
  window.addEventListener('scroll', mark, {passive: true})
  mark()
}
