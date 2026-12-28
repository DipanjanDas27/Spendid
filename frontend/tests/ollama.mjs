import assert from 'node:assert/strict'
import { signedInBrowser } from './signedInBrowser.mjs'

await signedInBrowser(async ({ page, errors }) => {
  const click = (name) =>
    page.getByRole('button', { name, exact: true }).click()
  const wait = (text) => page.getByText(text, { exact: true }).first().waitFor()
  const send = async () => {
    await click('Send to AI')
    await page
      .getByText('Waiting for AI…')
      .waitFor({ state: 'hidden', timeout: 96000 })
    console.log(await page.locator('.assistant').allTextContents())
  }
  let posts = 0
  page.on('request', (r) => {
    if (r.method() === 'POST' && r.url().endsWith('/transactions')) posts++
  })
  await click('New transaction')
  const dialog = page.getByRole('dialog')
  await dialog
    .getByLabel('Description')
    .fill('Milk, bread and vegetables from supermarket')
  await dialog.getByLabel(/Total amount/).fill('125.45')
  await click('Preview AI category suggestion')
  await wait('Review what goes to Ollama on this computer · qwen3:4b')
  await click('Cancel')
  await click('Preview AI category suggestion')
  await send()
  await wait('Use Groceries')
  const category = dialog.getByRole('combobox', { name: 'Category' })
  assert.equal(await category.inputValue(), '')
  await click('Use Groceries')
  assert.equal(
    await category.locator('option:checked').innerText(),
    'Groceries',
  )
  assert.equal(posts, 0)
  await click('Save')
  await dialog.waitFor({ state: 'hidden' })
  await wait('₹125.45')
  assert.equal(posts, 1)
  await click('Preview AI insight')
  await wait('125.45')
  await send()
  await wait(
    /(Spending after refunds rose|Net cash flow fell) by INR 125\.45 compared with the previous month/,
  )
  assert.equal(posts, 1)
  assert.deepEqual(errors, [])
  console.log(
    'Groceries selected, one expense saved, INR 125.45 monthly change verified',
  )
})
