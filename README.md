

to get budget item list from the server:
```
sudo -i -u postgres psql -d budgetapp
budgetapp=# select id, name from budget_item where budget_id=1;
```
budget item list:
```
 id |         name         
----+----------------------
  1 | Household
  2 | Gas
  3 | Internet
  4 | Phone
  5 | Pet
  6 | Pet Insurance
  7 | Dental Insurance
  8 | Tyler PDF
  9 | Megan PDF
 10 | Restaurants
 11 | Netflix
 12 | Car Insurance
 13 | Car Maintenance
 14 | Accountant
 15 | Trash
 16 | Car Registration
 17 | HOA Dues
 18 | Disability Insurance
 19 | New Phones
 20 | House Maintenance
 21 | Animal Sanctuary
 22 | Therapy
 23 | Hair Cut
 24 | Life Insurance
 25 | Gifts
 26 | Special Restaurants
 27 | Unplanned
 31 | Utilities
 32 | Health Insurance
 46 | Massage
 47 | Eye doctor
 48 | Dentist
 49 | Sprinklers
 50 | Bed
 58 | Vacation
 59 | Medicine
 60 | Date night

```